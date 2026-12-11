#!/usr/bin/env python3
"""The translation glossary: term words, linked lines, and the lang files they fill.

Data (``src/main/resources/assets/dungeontrain/glossary/``):
  terms.json             every term (its English spellings, About, notes, optional own key)
  forms.json             each language's extra forms beyond Basic and Plural
  templates/<loc>.json   lang key -> the translated line with term tokens

The words are ordinary lang keys: a term's Basic is its own ``key`` (an item name, say) or
``term.dungeontrain.<id>``; every other form is ``term.dungeontrain.<id>.form.<form>``. A language's
lang file always carries its linked lines FILLED IN, so everything that reads lang files raw (the
dedicated server, Discord posts, the relay, the website) sees plain text. The game reads the
template only to refill a line live when a translator changes a word.

Token grammar (the same as ``client/localization/glossary/TermTemplate.java``):
  {{id}}        the Basic word
  {{Id}}        the same, first letter capitalised
  {{id:form}}   one of the language's forms; empty falls back to Basic

Commands:
  render [--check]   rewrite each linked line from its template + the language's words;
                     --check only reports lines that are out of date (CI)
  report             what ``seed`` would do, without writing anything
  seed               add the English Basic words, each language's Basic words, and link
                     existing translated lines that contain the word; then stamp provenance
"""
from __future__ import annotations

import argparse
import collections
import json
import re
import subprocess
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
ASSETS = REPO / "src/main/resources/assets/dungeontrain"
LANG = ASSETS / "lang"
GLOSSARY = ASSETS / "glossary"
TEMPLATES = GLOSSARY / "templates"
SEED_WORDS = Path(__file__).resolve().parent / "glossary_seed_words.json"
PROVENANCE = REPO / "localization/provenance"
SOURCE = "en_us"
TERM_PREFIX = "term.dungeontrain."
PLURAL = "plural"
#: Seeded words that are not a copy of an existing line are written by this model.
SEED_AUTHOR = "Opus 5.5 (Claude)"
#: Languages written without spaces between words, where a term is found as a substring.
UNSPACED = {"ja_jp", "zh_cn", "zh_tw", "th_th", "ko_kr"}
#: Languages that capitalise every noun, so a word's case is never folded.
NOUN_CAPITALS = {"de_de"}

TOKEN = re.compile(r"\{\{([a-zA-Z][a-z0-9_]*)(?::([a-z][a-z0-9_]*))?}}")


# ---------------------------------------------------------------- data


def load_json(path: Path) -> dict:
    with open(path, encoding="utf-8") as fh:
        return json.load(fh)


def terms() -> dict[str, dict]:
    return load_json(GLOSSARY / "terms.json")["terms"]


def forms_for(locale: str) -> list[str]:
    extra = load_json(GLOSSARY / "forms.json").get("forms", {}).get(locale, [])
    return ["", PLURAL] + [f["id"] for f in extra]


def locales() -> list[str]:
    return sorted(p.stem for p in LANG.glob("*.json") if p.stem != SOURCE)


def key_for(term_id: str, form: str, all_terms: dict[str, dict]) -> str:
    """The lang key holding one form of a term."""
    if not form:
        own = all_terms.get(term_id, {}).get("key", "")
        return own or TERM_PREFIX + term_id
    return f"{TERM_PREFIX}{term_id}.form.{form}"


# ---------------------------------------------------------------- tokens


def capitalise(word: str) -> str:
    """First letter upper-cased, like Java's Character.toUpperCase on the first code point."""
    if not word:
        return word
    first = word[0].upper()
    return (first if len(first) == 1 else word[0]) + word[1:]


def fill(template: str, word) -> str:
    """``template`` with every token replaced; ``word(term, form)`` returns a word or None."""
    def one(m: re.Match) -> str:
        raw, form = m.group(1), m.group(2) or ""
        caps = raw[0].isupper()
        term = raw[0].lower() + raw[1:] if caps else raw
        w = word(term, form)
        if not (w or "").strip() and form:
            w = word(term, "")
        if not (w or "").strip():
            w = term.replace("_", " ")
        return capitalise(w) if caps else w
    return TOKEN.sub(one, template)


def tokens(template: str) -> list[tuple[str, str]]:
    out = []
    for m in TOKEN.finditer(template):
        raw = m.group(1)
        out.append((raw[0].lower() + raw[1:], m.group(2) or ""))
    return out


# ---------------------------------------------------------------- lang file editing


def set_values(path: Path, values: dict[str, str]) -> None:
    """Rewrite existing keys' values in place, keeping the file's own layout and line endings."""
    raw = path.read_bytes().decode("utf-8")
    for key, value in values.items():
        pattern = re.compile(r'^(\s*' + re.escape(json.dumps(key, ensure_ascii=False))
                             + r'\s*:\s*)"(?:[^"\\]|\\.)*"', re.M)
        new, n = pattern.subn(lambda m: m.group(1) + json.dumps(value, ensure_ascii=False), raw, count=1)
        if n != 1:
            raise SystemExit(f"{path.name}: could not find {key}")
        raw = new
    path.write_bytes(raw.encode("utf-8"))


def add_keys(path: Path, entries: dict[str, str]) -> None:
    """Append new keys before the closing brace, in the file's own style."""
    if not entries:
        return
    raw = path.read_bytes().decode("utf-8")
    newline = "\r\n" if "\r\n" in raw else "\n"
    end = raw.rstrip().rfind("}")
    body = raw[:end].rstrip()
    lines = [f'  {json.dumps(k, ensure_ascii=False)}: {json.dumps(v, ensure_ascii=False)}'
             for k, v in entries.items()]
    sep = "," if not body.endswith("{") else ""
    path.write_bytes((body + sep + newline + ("," + newline).join(lines) + newline + "}" + newline)
                     .encode("utf-8"))


# ---------------------------------------------------------------- render


def render(check: bool) -> int:
    all_terms = terms()
    stale = 0
    for tpl_path in sorted(TEMPLATES.glob("*.json")):
        locale = tpl_path.stem
        lang_path = LANG / f"{locale}.json"
        lang = load_json(lang_path)
        templates = load_json(tpl_path)
        allowed = set(forms_for(locale))

        def word(term: str, form: str) -> str | None:
            return lang.get(key_for(term, form, all_terms))

        changes = {}
        for key, template in templates.items():
            for term, form in tokens(template):
                if term not in all_terms:
                    print(f"❌ {locale} {key}: unknown term {term}")
                    stale += 1
                if form not in allowed:
                    print(f"❌ {locale} {key}: {locale} has no form {form}")
                    stale += 1
            if key not in lang:
                print(f"❌ {locale}: template for {key}, which {locale}.json does not have")
                stale += 1
                continue
            filled = fill(template, word)
            if lang[key] != filled:
                changes[key] = filled
        if changes:
            stale += len(changes) if check else 0
            for key, value in changes.items():
                print(f"{'❌' if check else '✏️ '} {locale} {key}: {lang[key]!r} -> {value!r}")
            if not check:
                set_values(lang_path, changes)
    if check and stale:
        print(f"\n{stale} problem(s). Fix: python3 scripts/localization/glossary.py render")
        return 1
    print("✅ glossary: every linked line matches its words" if check else "glossary: rendered")
    return 0


# ---------------------------------------------------------------- seed


def english_basic(term_id: str, term: dict) -> str:
    return term["mentions"][0]


def fold_case(word: str, english: str, locale: str) -> str:
    """A label's capital first letter dropped when the English term is lower case."""
    if locale in NOUN_CAPITALS or not word or not english or english[0].isupper():
        return word
    if len(word) > 1 and word[1:2].isupper():
        return word   # an acronym or all-caps label: leave it
    return word[0].lower() + word[1:]


def seed_words(english: dict, langs: dict[str, dict]) -> dict[str, dict[str, tuple[str, str]]]:
    """locale -> term -> (word, source key it was copied from, or "" when from the seed file)."""
    all_terms = terms()
    seeded = load_json(SEED_WORDS) if SEED_WORDS.is_file() else {}
    out: dict[str, dict[str, tuple[str, str]]] = {loc: {} for loc in langs}
    for term_id, term in all_terms.items():
        if term.get("key"):
            continue   # its Basic word is its own key, already translated
        name = english_basic(term_id, term)
        exact = [k for k, v in english.items()
                 if v.strip().lower() == name.lower() and not k.startswith(TERM_PREFIX)]
        # Prefer English lines written exactly like the term (lower case "carriage" over the
        # "Carriage" tab label), so the copied word's case is already right.
        exact.sort(key=lambda k: (english[k].strip() != name, k))
        for loc, lang in langs.items():
            found = [(lang[k], k) for k in exact if lang.get(k, "").strip()]
            if found:
                counts = collections.Counter(fold_case(w, name, loc) for w, _ in found)
                best = counts.most_common(1)[0][0]
                source = next(k for w, k in found if fold_case(w, name, loc) == best)
                out[loc][term_id] = (best, source)
            elif seeded.get(loc, {}).get(term_id):
                out[loc][term_id] = (seeded[loc][term_id], "")
            elif term.get("kind") == "mod":
                # A mod's name stays in English unless a translator chooses otherwise.
                out[loc][term_id] = (name, "")
    return out


def contains(text: str, word: str, locale: str) -> list[tuple[int, int, bool]]:
    """Spans of ``word`` (or it capitalised) in ``text``: (start, end, capitalised)."""
    spans = []
    for variant, caps in ((word, False), (capitalise(word), True)):
        if caps and variant == word:
            continue
        start = 0
        while (at := text.find(variant, start)) >= 0:
            end = at + len(variant)
            ok = locale in UNSPACED or (
                (at == 0 or not text[at - 1].isalnum()) and (end == len(text) or not text[end].isalnum()))
            # Never inside a URL or file name ("twitch.tv/…").
            before = text[at - 1] if at else ""
            after = text[end] if end < len(text) else ""
            if ok and before not in (".", "/") and after != "/":
                spans.append((at, end, caps))
            start = at + 1
    return spans


def link_lines(english: dict, langs: dict[str, dict], words) -> dict[str, dict[str, str]]:
    """locale -> key -> template, for lines whose English uses a term and whose text has its word."""
    all_terms = terms()
    by_length = sorted(all_terms, key=lambda t: -max(len(m) for m in all_terms[t]["mentions"]))
    mention_rx = {t: re.compile(r"(?<![A-Za-z])(" + "|".join(re.escape(m) for m in all_terms[t]["mentions"])
                                + r")(?![A-Za-z])", re.I) for t in all_terms}
    term_keys = {key_for(t, "", all_terms) for t in all_terms}
    out: dict[str, dict[str, str]] = {loc: {} for loc in langs}
    for loc, lang in langs.items():
        for key, en_value in english.items():
            if key.startswith(TERM_PREFIX) or key in term_keys or key not in lang:
                continue
            text = lang[key]
            taken: list[tuple[int, int, str, bool]] = []
            for term_id in by_length:
                if not mention_rx[term_id].search(en_value):
                    continue
                word = words(loc, term_id)
                if not word:
                    continue
                for at, end, caps in contains(text, word, loc):
                    if any(at < e and end > s for s, e, _, _ in taken):
                        continue
                    taken.append((at, end, term_id, caps))
            if not taken:
                continue
            taken.sort()
            template, cursor = [], 0
            for at, end, term_id, caps in taken:
                template.append(text[cursor:at])
                raw = term_id[0].upper() + term_id[1:] if caps else term_id
                template.append("{{" + raw + "}}")
                cursor = end
            template.append(text[cursor:])
            out[loc][key] = "".join(template)
    return out


def seed(write: bool) -> int:
    all_terms = terms()
    english = load_json(LANG / f"{SOURCE}.json")
    langs = {loc: load_json(LANG / f"{loc}.json") for loc in locales()}
    new_english = {TERM_PREFIX + t: english_basic(t, term) for t, term in all_terms.items()
                   if not term.get("key") and TERM_PREFIX + t not in english}
    seeded = seed_words(english, langs)

    def words(loc: str, term_id: str) -> str | None:
        own = all_terms[term_id].get("key")
        if own:
            return langs[loc].get(own)
        key = TERM_PREFIX + term_id
        return langs[loc].get(key) or seeded[loc].get(term_id, (None, ""))[0]

    links = link_lines(english, langs, words)
    missing = {loc: sorted(t for t, term in all_terms.items()
                           if not term.get("key") and t not in seeded[loc]
                           and TERM_PREFIX + t not in langs[loc])
               for loc in langs}
    print(f"English: {len(new_english)} new term word(s)")
    for loc in langs:
        copied = sum(1 for w, src in seeded[loc].values() if src)
        print(f"{loc}: {copied} copied, {len(seeded[loc]) - copied} from the seed file, "
              f"{len(links[loc])} line(s) linked" + (f", MISSING {missing[loc]}" if missing[loc] else ""))
    if not write:
        return 0
    if any(missing.values()):
        print("❌ some languages have no word for a term: add them to " + SEED_WORDS.name)
        return 1

    add_keys(LANG / f"{SOURCE}.json", new_english)
    copied_from: dict[str, dict[str, str]] = {}
    for loc, lang in langs.items():
        entries = {TERM_PREFIX + t: w for t, (w, _) in seeded[loc].items() if TERM_PREFIX + t not in lang}
        add_keys(LANG / f"{loc}.json", entries)
        copied_from[loc] = {TERM_PREFIX + t: src for t, (w, src) in seeded[loc].items() if src}
        existing = load_json(TEMPLATES / f"{loc}.json") if (TEMPLATES / f"{loc}.json").is_file() else {}
        merged = {**links[loc], **existing}
        if merged:
            TEMPLATES.mkdir(parents=True, exist_ok=True)
            (TEMPLATES / f"{loc}.json").write_text(
                json.dumps(dict(sorted(merged.items())), ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    subprocess.run([sys.executable, str(Path(__file__).parent / "stamp-provenance.py"),
                    "--sync", "--author", SEED_AUTHOR], check=True)
    credit_copies(copied_from)
    return render(check=False)


def credit_copies(copied_from: dict[str, dict[str, str]]) -> None:
    """A word copied from an existing line keeps that line's author and reviewer."""
    sys.path.insert(0, str(Path(__file__).parent))
    import provenance_io  # noqa: E402  (sibling module, path set just above)
    for loc, pairs in copied_from.items():
        path = PROVENANCE / f"{loc}.json"
        if not pairs or not path.is_file():
            continue
        prov = provenance_io.load_provenance(path)
        for new_key, source_key in pairs.items():
            src = prov.get(source_key)
            if src and new_key in prov:
                prov[new_key] = {**prov[new_key], "author": src.get("author", ""),
                                 "reviewer": src.get("reviewer", "")}
        provenance_io.write_provenance(path, prov)


# ---------------------------------------------------------------- main


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = parser.add_subparsers(dest="command", required=True)
    r = sub.add_parser("render")
    r.add_argument("--check", action="store_true")
    sub.add_parser("report")
    sub.add_parser("seed")
    args = parser.parse_args(argv)
    if args.command == "render":
        return render(args.check)
    return seed(write=args.command == "seed")


if __name__ == "__main__":
    sys.exit(main())

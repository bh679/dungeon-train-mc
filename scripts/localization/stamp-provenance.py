#!/usr/bin/env python3
"""Stamp the per-line translation provenance sidecars for a new wave or review pass.

The two recipes (composable in one run — sync happens first, then stamps):

  New translation wave (after adding lang keys):
      python3 scripts/localization/stamp-provenance.py --sync --author 'Opus 4.8 (Claude)'
    Adds every lang key missing from provenance as {author: NAME, reviewer: "",
    source_hash: <digest of its current English>},
    deletes orphaned entries, and rewrites each sidecar in its lang file's key order.
    Existing entries are preserved untouched.

  Human review pass (after a translator reviews/revises lines):
      python3 scripts/localization/stamp-provenance.py --locale zh_cn \
          --author 阿世xAsh --reviewer 阿世xAsh --prefix gui.dungeontrain.support.
    Restamps author and/or reviewer on the selected existing keys. Selection is one
    of --keys / --prefix / --all. Restamping --author WITHOUT --reviewer resets
    reviewer to "" — a re-translated line invalidates its previous review. Any stamp
    also refreshes source_hash to the current English: the line now attests it.

Re-run --sync after editing en_us.json. Existing entries keep their source_hash (that
is how "English changed since this was reviewed" is detected), but the shipped manifest's
source_changed lists are rebuilt from the current English and check-provenance.py fails
until they are.

Names passed to --author / --reviewer must exist in ``localization/authors.json``
(reviewers must be registered as human) — register a new model or translator there
first, so the AI-vs-human measurement in check-provenance.py stays computable.

Only --refresh writes the GENERATED, SHIPPED files below; --sync and stamps leave them alone.
Every PR that adds a key used to rewrite the same counts in ~21 files, so any two such PRs
conflicted and re-ran CI. Now a branch never touches them: the build regenerates them into
the jar (build.gradle generateTranslationCounts, which runs --refresh into build/generated/),
version-bump.yml refreshes main's committed copy after each merge (the relay reads that copy),
and check-generated-untouched.py fails a PR that edits them. Never hand-edit them:

  * the count fields (total_keys / ai_authored / ai_unreviewed) in
    ``localization_credits/<locale>.json``, behind the AI-fraction ring in the
    language list; and
  * ``localization_provenance/<locale>.json``, the per-unit manifest of which lines
    are AI-authored-and-unreviewed, which the in-game translation editor filters on.
    Those manifests span the narrative books too, so they are rebuilt globally
    regardless of any --namespace / --locale filter.

  Derived files only (no sidecar or lang file is written, so no author/reviewer moves):
      python3 scripts/localization/stamp-provenance.py --refresh \
          [--credits-dir D --contributors-file F --manifest-dir M]
    Rebuilds just the generated files above from the sidecars as they stand. version-bump.yml
    runs it on main after every merge; the Gradle task runs it with the three flags pointing
    into build/generated/. --credits-dir must already hold the credit files (their hand-edited
    fields); the counts are written into them. Needs the complete checkout: the manifests span
    the narrative books under src/main/resources/data, and a copy without them would drop those
    entries.

There is no --dry-run: sidecars are git-tracked, so ``git diff`` is the dry run.

Usage:
  python3 scripts/localization/stamp-provenance.py --sync --author NAME
  python3 scripts/localization/stamp-provenance.py --refresh
  python3 scripts/localization/stamp-provenance.py [--locale L ...] \
      [--author NAME] [--reviewer NAME] (--keys K ... | --prefix P | --all)
"""
import argparse
import dataclasses
import json
import sys
from pathlib import Path

import provenance_io


def sync_locale(lang: dict[str, str], prov: dict, author: str | None,
                english: dict[str, str] | None = None) -> tuple[dict, int, int]:
    """A new sidecar aligned to the lang file: (synced, added_count, removed_count).

    New entries record the digest of ``english`` (key -> current English text) they were
    translated from; existing entries keep theirs — that is the whole point of the field,
    so an English edit shows up as "changed since" rather than being silently absorbed.
    """
    english = english or {}
    missing = [k for k in lang if k not in prov]
    if missing and not author:
        raise ValueError(
            f"{len(missing)} key(s) need provenance (e.g. {', '.join(missing[:3])}) — "
            f"pass --author '<who translated them>'"
        )
    synced = {
        key: dict(prov[key]) if key in prov else {
            "author": author, "reviewer": "", "source_hash": source_hash_for(english, key)}
        for key in lang  # lang-file order; orphans drop out by construction
    }
    return synced, len(missing), len(set(prov) - set(lang))


def select_keys(prov: dict, keys: list[str] | None, prefix: str | None,
                select_all: bool) -> list[str]:
    """The existing keys a stamp operation applies to (raises on a bad selection)."""
    if select_all:
        return list(prov)
    if prefix is not None:
        matched = [k for k in prov if k.startswith(prefix)]
        if not matched:
            raise ValueError(f"--prefix {prefix!r} matched no keys")
        return matched
    absent = [k for k in keys if k not in prov]
    if absent:
        raise ValueError(
            f"--keys named {len(absent)} key(s) not in the sidecar "
            f"(e.g. {', '.join(absent[:3])}) — sync first if they are new"
        )
    return list(keys)


def source_hash_for(english: dict[str, str], key: str) -> str:
    """The digest to stamp for ``key``: of its current English, or ``""`` when this
    namespace's English is not in the repo (the siblings)."""
    return provenance_io.source_hash(english[key]) if key in english else ""


def stamp_locale(prov: dict, targets: list[str], author: str | None,
                 reviewer: str | None, english: dict[str, str] | None = None) -> dict:
    """A new sidecar with author/reviewer restamped on ``targets``.

    Either stamp attests the English of this moment — a translator worked from it, a
    reviewer read it — so both refresh ``source_hash`` from ``english``.
    """
    english = english or {}
    stamped = {key: dict(entry) for key, entry in prov.items()}
    for key in targets:
        if author is not None:
            stamped[key]["author"] = author
            # A changed translation invalidates the previous review.
            stamped[key]["reviewer"] = reviewer if reviewer is not None else ""
        elif reviewer is not None:
            stamped[key]["reviewer"] = reviewer
        if author is not None or reviewer is not None:
            stamped[key]["source_hash"] = source_hash_for(english, key)
    return stamped


def refresh_credit_counts(locale: str, prov: dict, authors: dict[str, str],
                          credits_dir: Path) -> list[Path]:
    """Stamp the generated AI-count fields into every credit file for ``locale``.

    Writes only when a file's counts would actually change (so untouched files stay
    byte-identical); returns the written paths. A locale with no credit file is a
    silent no-op — the ring is simply absent in game.
    """
    counts = provenance_io.credit_counts(prov, authors)
    written: list[Path] = []
    for path in provenance_io.credit_paths_for_locale(credits_dir, locale):
        credit = provenance_io.load_credit(path)
        if all(credit.get(field) == value for field, value in counts.items()):
            continue
        # New fields append after the hand-edited ones; existing counts update in place.
        provenance_io.write_credit(path, {**credit, **counts})
        written.append(path)
    return written


def refresh_contributors(lang_dir: Path, prov_dir: Path, authors: dict[str, str],
                         urls: dict[str, str], contributors_file: Path,
                         hidden: set[str] | frozenset[str] = frozenset()) -> bool:
    """Regenerate the shipped translator-credits file from ALL locales; True if it changed.

    Global (not per-locale), so it is rebuilt from every sidecar regardless of any
    ``--locale`` filter — the file must reflect the whole picture. Byte-identical writes
    are skipped so an unchanged file never churns.
    """
    built = provenance_io.build_contributors(lang_dir, prov_dir, authors, urls, hidden)
    if contributors_file.is_file():
        try:
            if provenance_io.load_contributors(contributors_file) == built:
                return False
        except (json.JSONDecodeError, ValueError):
            pass  # unparseable/absent -> rewrite
    provenance_io.write_contributors(contributors_file, built)
    return True


def process_locale(locale: str, lang_dir: Path, prov_dir: Path,
                   args: argparse.Namespace, english: dict[str, str] | None = None) -> tuple[dict, str]:
    """Compute one locale's updated sidecar; returns (new sidecar, summary line).

    Pure — the caller writes only after every locale computes cleanly, so a bad
    --keys selection on locale N can't leave locales 1..N-1 half-stamped on disk.
    """
    lang = provenance_io.load_lang(lang_dir / f"{locale}.json")
    prov_path = prov_dir / f"{locale}.json"
    prov = provenance_io.load_provenance(prov_path) if prov_path.is_file() else {}

    added = removed = 0
    if args.sync:
        prov, added, removed = sync_locale(lang, prov, args.author, english)

    stamped = 0
    if args.selecting:
        targets = select_keys(prov, args.keys, args.prefix, args.all)
        prov = stamp_locale(prov, targets, args.author, args.reviewer, english)
        stamped = len(targets)

    parts = ["counts only"] if not (args.sync or args.selecting) else []
    if args.sync:
        parts.append(f"added {added}, removed {removed}, order synced")
    if args.selecting:
        what = " + ".join(
            f for f, v in (("author", args.author), ("reviewer", args.reviewer)) if v is not None
        )
        parts.append(f"stamped {what} on {stamped} key(s)")
    return prov, f"OK: {locale} — {'; '.join(parts)}."


def run_namespace(ns: provenance_io.Namespace, args: argparse.Namespace,
                  authors: dict[str, str], urls: dict[str, str]) -> int:
    """Stamp one namespace's sidecars. Prints per-locale summaries; returns an exit code.

    Computes every target locale before writing any, so a bad --keys selection can't leave
    a namespace half-stamped. Credit/contributor refresh is skipped for namespaces that carry
    none (siblings: ``credits_dir``/``contributors_file`` are None).
    """
    if not ns.lang_dir.is_dir():
        print(f"ERROR: lang dir not found at {ns.lang_dir}", file=sys.stderr)
        return 2
    all_locales = provenance_io.locales(ns.lang_dir)
    if args.locale:
        unknown = sorted(set(args.locale) - set(all_locales))
        # In single-namespace mode an unknown locale is a usage error; across the namespace
        # table it just means "not present here" (e.g. zh_cn isn't in discordpresence).
        if unknown and args.single_namespace:
            print(f"ERROR: unknown locale(s): {', '.join(unknown)}", file=sys.stderr)
            return 2
        targets = [loc for loc in args.locale if loc in all_locales]
    else:
        targets = all_locales

    english = provenance_io.english_lang(ns)
    results: list[tuple[str, dict, str]] = []
    for locale in targets:
        try:
            prov, summary = process_locale(locale, ns.lang_dir, ns.prov_dir, args, english)
            results.append((locale, prov, summary))
        except ValueError as exc:
            label = locale if args.single_namespace else f"{ns.name}/{locale}"
            print(f"Provenance stamp FAILED:\n  - {label}: {exc}", file=sys.stderr)
            return 1
    for locale, prov, summary in results:
        # --refresh alone never writes a sidecar: it must not be able to move a credit.
        if args.sync or args.selecting:
            provenance_io.write_provenance(ns.prov_dir / f"{locale}.json", prov)
        if ns.credits_dir is not None and args.write_generated:
            stamped = refresh_credit_counts(locale, prov, authors, ns.credits_dir)
            if stamped:
                names = ", ".join(p.name for p in stamped)
                summary = f"{summary[:-1]}; counts refreshed in {names}."
        print(summary)

    # The translator-credits file is global — always rebuilt from every sidecar, whatever
    # the --locale filter, so it never goes stale relative to a review pass elsewhere.
    if ns.contributors_file is not None and args.write_generated:
        if refresh_contributors(ns.lang_dir, ns.prov_dir, authors, urls, ns.contributors_file,
                                provenance_io.load_author_optouts(args.authors_file)):
            print(f"OK: regenerated {ns.contributors_file.name}.")
    return 0


def resolve_namespaces(args: argparse.Namespace) -> list[provenance_io.Namespace] | int:
    """The namespaces to operate on, or an error code. Sets ``args.single_namespace``.

    Explicit --lang-dir/--provenance-dir → one ad-hoc namespace (used by the tests and for
    one-off runs). Otherwise the full namespace table, optionally filtered by --namespace.
    """
    if args.lang_dir is not None or args.provenance_dir is not None:
        args.single_namespace = True
        return [provenance_io.Namespace(
            "(explicit)",
            args.lang_dir or provenance_io.DEFAULT_LANG_DIR,
            args.provenance_dir or provenance_io.DEFAULT_PROVENANCE_DIR,
            args.credits_dir, args.contributors_file)]
    args.single_namespace = False
    # --credits-dir / --contributors-file redirect dungeontrain's generated credit files
    # (the Gradle task writes them under build/generated/, never into the source tree).
    table = [dataclasses.replace(
        n,
        credits_dir=args.credits_dir or n.credits_dir,
        contributors_file=args.contributors_file or n.contributors_file)
        if n.credits_dir is not None else n
        for n in provenance_io.namespaces()]
    if args.namespace:
        unknown = sorted(set(args.namespace) - {n.name for n in table})
        if unknown:
            print(f"ERROR: unknown namespace(s): {', '.join(unknown)}", file=sys.stderr)
            return 2
        return [n for n in table if n.name in args.namespace]
    return table


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--lang-dir", type=Path, default=None,
                        help="operate on one explicit lang dir (default: the namespace table)")
    parser.add_argument("--provenance-dir", type=Path, default=None)
    parser.add_argument("--authors-file", type=Path, default=provenance_io.DEFAULT_AUTHORS_FILE)
    parser.add_argument("--credits-dir", type=Path, default=None)
    parser.add_argument("--contributors-file", type=Path, default=None)
    parser.add_argument("--manifest-dir", type=Path, default=None,
                        help="where to write the shipped localization_provenance manifests "
                             "(default: the assets dir; ignored on an explicit --lang-dir run)")
    parser.add_argument("--narrative-provenance-dir", type=Path,
                        default=provenance_io.DEFAULT_NARRATIVE_PROVENANCE_DIR,
                        help="narrative sidecars behind each manifest's 'books' field")
    parser.add_argument("--namespace", action="append",
                        help="restrict to namespace(s); default all "
                             "(dungeontrain + siblings)")
    parser.add_argument("--locale", action="append",
                        help="restrict to specific locale(s); default all non-en_us")
    parser.add_argument("--sync", action="store_true",
                        help="align each sidecar's key set + order to its lang file")
    parser.add_argument("--refresh", action="store_true",
                        help="regenerate the derived count/credit/manifest files from the "
                             "sidecars (the ONLY way they are written outside an explicit "
                             "--lang-dir test run; branches must not commit them)")
    parser.add_argument("--author", help="author name: fills new keys under --sync, "
                                         "restamps selected keys with --keys/--prefix/--all")
    parser.add_argument("--reviewer", help="reviewer name for the selected keys")
    parser.add_argument("--keys", nargs="+", help="explicit keys to stamp")
    parser.add_argument("--prefix", help="stamp every key starting with this prefix")
    parser.add_argument("--all", action="store_true", help="stamp every key")
    args = parser.parse_args(argv)

    selections = [s for s in (args.keys is not None, args.prefix is not None, args.all) if s]
    args.selecting = bool(selections)
    if len(selections) > 1:
        print("ERROR: --keys, --prefix and --all are mutually exclusive", file=sys.stderr)
        return 2
    if args.selecting and args.author is None and args.reviewer is None:
        print("ERROR: a selection needs --author and/or --reviewer to stamp", file=sys.stderr)
        return 2
    if args.reviewer is not None and not args.selecting:
        print("ERROR: --reviewer needs a selection (--keys / --prefix / --all)", file=sys.stderr)
        return 2
    if not args.sync and not args.selecting and not args.refresh:
        print("ERROR: nothing to do — pass --sync, --refresh and/or a stamp selection",
              file=sys.stderr)
        return 2

    if not args.authors_file.is_file():
        print(f"ERROR: author registry not found at {args.authors_file}", file=sys.stderr)
        return 2
    try:
        authors = provenance_io.load_authors(args.authors_file)
    except (json.JSONDecodeError, ValueError) as exc:
        print(f"ERROR: bad author registry — {exc}", file=sys.stderr)
        return 2
    if args.author is not None and args.author not in authors:
        print(f"ERROR: author {args.author!r} is not in {args.authors_file} — register "
              f"the name (as \"ai\" or \"human\") first", file=sys.stderr)
        return 1
    if args.reviewer is not None:
        if args.reviewer not in authors:
            print(f"ERROR: reviewer {args.reviewer!r} is not in {args.authors_file} — "
                  f"register the name first", file=sys.stderr)
            return 1
        if authors[args.reviewer] != "human":
            print(f"ERROR: reviewer {args.reviewer!r} is registered as "
                  f"{authors[args.reviewer]!r} — only a human can human-review",
                  file=sys.stderr)
            return 1

    ns_list = resolve_namespaces(args)
    if isinstance(ns_list, int):
        return ns_list
    # An explicit --lang-dir run writes only where its flags point (the tests), so it keeps
    # refreshing; on the real tree only --refresh touches the generated files.
    args.write_generated = args.refresh or args.single_namespace

    urls = provenance_io.load_author_urls(args.authors_file)
    rc = 0
    for ns in ns_list:
        rc = run_namespace(ns, args, authors, urls) or rc

    # The shipped manifests are global: one file per locale covering every lang namespace
    # plus the books, so they are rebuilt from the full table regardless of --namespace /
    # --locale. Skipped on the explicit single-dir path (the tests) unless --manifest-dir
    # says where to put them, so a test run can never write into the real assets tree.
    if rc == 0 and args.write_generated and (
            args.manifest_dir is not None or not args.single_namespace):
        changed = provenance_io.refresh_manifests(
            authors,
            # An explicit --lang-dir run is self-contained (the tests): it manifests only that
            # workspace's namespace. Otherwise the FULL table, never the --namespace-filtered
            # subset, because one manifest covers all of them.
            lang_dir=ns_list[0].lang_dir if args.single_namespace
            else provenance_io.DEFAULT_LANG_DIR,
            ns_list=ns_list if args.single_namespace else None,
            narrative_prov_dir=args.narrative_provenance_dir,
            manifest_dir=args.manifest_dir or provenance_io.DEFAULT_MANIFEST_DIR)
        if changed:
            print(f"OK: refreshed {len(changed)} localization_provenance manifest(s).")
    return rc


if __name__ == "__main__":
    sys.exit(main())

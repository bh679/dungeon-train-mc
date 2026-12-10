"""Translators' notes on shipped lines: ``assets/dungeontrain/localization_notes/<locale>.json``.

A translator can leave a one-line note on a line they translate (why they chose the wording). The
relay keeps it with the submission as ``translatorNote``; once the line is approved,
``import-approved-translations.py`` calls :func:`update_notes` to keep the note beside the shipped
text, so the next translator of that line sees it in game (``TranslatorNoteRegistry``)::

    {"lang":  {"<key>":        {"note": "...", "by": "...", "value_hash": "<16 hex>"}},
     "books": {"<book>#<field>": {...}}}

``value_hash`` is the first 16 hex digits of the SHA-256 of the line the note explains. The game
shows a note only while the line still reads that way, and :func:`update_notes` drops any note
whose line has since changed, so a note can never describe text that is gone.

The provenance sidecars are deliberately not used: they are held in strict lockstep with the lang
files by CI, and a note is optional, per line and player-written.
"""
from __future__ import annotations

import hashlib
import json
from pathlib import Path
from typing import Callable, Iterable

#: Must match the relay's MAX_TRANSLATOR_NOTE_CHARS and the mod's TranslatorNoteDrafts.MAX_NOTE_CHARS.
MAX_NOTE_CHARS = 2000
MAX_BY_CHARS = 48

REPO = Path(__file__).resolve().parents[2]
DEFAULT_NOTES_DIR = REPO / "src/main/resources/assets/dungeontrain/localization_notes"

BODIES = {"lang": "lang", "book": "books"}


def note_value_hash(value: str) -> str:
    """Must match ``TranslatorNoteRegistry.valueHash``."""
    return hashlib.sha256((value or "").encode("utf-8")).hexdigest()[:16]


def clean(text: object, limit: int = MAX_NOTE_CHARS) -> str:
    """One line, trimmed, capped. ``""`` for anything that is not a string."""
    if not isinstance(text, str):
        return ""
    flat = " ".join(text.split())
    return flat[:limit].strip()


def load(path: Path) -> dict:
    """A notes file as ``{"lang": {...}, "books": {...}}``; empty bodies when absent."""
    data = json.loads(path.read_text(encoding="utf-8")) if path.is_file() else {}
    return {body: dict(data.get(body) or {}) for body in BODIES.values()}


def write(path: Path, notes: dict) -> None:
    """Write sorted and stable, or delete the file when there is nothing left in it."""
    bodies = {body: dict(sorted(entries.items())) for body, entries in notes.items() if entries}
    if not bodies:
        if path.is_file():
            path.unlink()
        return
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(bodies, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def update_notes(rows: Iterable[dict], current_value: Callable[[dict], str | None],
                 rank: Callable[[dict, int], tuple], notes_dir: Path = DEFAULT_NOTES_DIR,
                 dry_run: bool = False) -> int:
    """Bring each touched locale's notes in line with what its files now ship.

    For every line an approved row touched: the best-ranked row (``rank``, the importer's own
    ``approval_rank``) whose value IS the line's text and that carries a note sets the note; a
    note whose ``value_hash`` no longer matches the line is removed. A line whose shipped text no
    approval with a note matches keeps any note that still matches it, from an earlier import.

    ``current_value(row)`` is the text the row's line reads now (after the import), or None when
    it cannot be read. Returns the number of notes set or removed.
    """
    by_line: dict[tuple, list[tuple]] = {}
    for index, row in enumerate(rows):
        body = BODIES.get(row.get("unitType"))
        if body is None:
            continue
        by_line.setdefault((row["locale"], body, row["unitId"]), []).append((rank(row, index), row))

    files: dict[str, dict] = {}
    changed = 0
    for (locale, body, unit_id), candidates in sorted(by_line.items(), key=lambda kv: kv[0]):
        shipped = current_value(candidates[0][1])
        if shipped is None:
            continue
        notes = files.setdefault(locale, load(notes_dir / f"{locale}.json"))
        entries = notes[body]
        wanted_hash = note_value_hash(shipped)
        winner = next((row for _, row in sorted(candidates, key=lambda c: c[0], reverse=True)
                       if row.get("value") == shipped and clean(row.get("translatorNote"))), None)
        before = entries.get(unit_id)
        if winner is not None:
            entries[unit_id] = {"note": clean(winner.get("translatorNote")),
                                "by": clean(winner.get("translator"), MAX_BY_CHARS),
                                "value_hash": wanted_hash}
        elif isinstance(before, dict) and before.get("value_hash") != wanted_hash:
            del entries[unit_id]
        if entries.get(unit_id) != before:
            changed += 1
    if not dry_run:
        for locale, notes in files.items():
            write(notes_dir / f"{locale}.json", notes)
    return changed

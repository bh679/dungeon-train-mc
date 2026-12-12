#!/usr/bin/env python3
"""Carry the website's own perk fields across the switch to tree.json as the perks page's source.

    python3 scripts/perks/seed_overlay.py <old-site-tree.json> --out overlay.json

Until Nov 2026 the perks page served a whole editor document (dp-relay `perks_tree`) keyed by editor
slugs ("c9r2k0"). Now it serves tree.json (game ids) and keeps only its own fields (dev notes, work,
reviewed, icon) per game id. This maps each old perk to its game id with tree-from-editor.py's `perk_id`
(names, OVERRIDES) and writes those fields for dp-relay's scripts/perks-seed-overlay.js. Perks the game
removed (REMOVED) or doesn't have are listed and left out. Input: the relay's document, bare or as
{"tree": …} (the backup's shape). Stdlib only.
"""

from __future__ import annotations

import argparse
import importlib.util
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
TREE = HERE.parents[1] / "src/main/resources/data/dungeontrain/perks/tree.json"
OVERLAY_FIELDS = ("dev", "work", "reviewed", "icon")

_spec = importlib.util.spec_from_file_location("tree_from_editor", HERE / "tree-from-editor.py")
CONVERTER = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(CONVERTER)


def overlay(old: dict, game: dict) -> tuple[list[dict], list[str]]:
    """(overlay rows by game id, old perks left out)."""
    old = old.get("tree", old)
    known = frozenset(p["id"] for p in game["perks"])
    rows, skipped = [], []
    for p in old["perks"]:
        gid = CONVERTER.perk_id(p, known)
        if gid not in known or gid in CONVERTER.REMOVED:
            skipped.append(f"{p['id']} ({p.get('name')})")
            continue
        rows.append({"id": gid, **{k: p[k] for k in OVERLAY_FIELDS if k in p}})
    return rows, skipped


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("old_tree", type=Path)
    ap.add_argument("--out", type=Path, required=True)
    ap.add_argument("--tree", type=Path, default=TREE)
    a = ap.parse_args()
    rows, skipped = overlay(json.loads(a.old_tree.read_text()), json.loads(a.tree.read_text()))
    a.out.write_text(json.dumps({"perks": rows}, indent=1, ensure_ascii=False) + "\n")
    print(f"wrote {a.out}: {len(rows)} perks")
    for s in skipped:
        print(f"  left out: {s}")
    return 0


if __name__ == "__main__":
    sys.exit(main())

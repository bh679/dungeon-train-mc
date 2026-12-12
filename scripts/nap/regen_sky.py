#!/usr/bin/env python3
"""Regenerate the nap farewell's sky geometry from the perks tree (see README.md).

    python3 scripts/nap/regen_sky.py                  # this checkout's tree.json → sky.json
    python3 scripts/nap/regen_sky.py --tree <file>    # another tree (e.g. `git show origin/dev/perks:…` saved to a file)

Geometry only: star positions and tiers, requirement lines plus every Engine line. No ids, names or text.
"""
from __future__ import annotations

import argparse
import json
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
TREE = REPO / "src/main/resources/data/dungeontrain/perks/tree.json"
SKY = REPO / "src/main/resources/assets/dungeontrain/nap/sky.json"


def sky(tree: dict, source: str) -> dict:
    perks = tree["perks"]
    if not perks or perks[0]["id"] != "root":
        raise ValueError("the tree's first perk must be the root")
    idx = {p["id"]: i for i, p in enumerate(perks)}
    lines = [[idx[l["a"]], idx[l["b"]]] for l in tree["links"]
             if (l["kind"] == "req" or "root" in (l["a"], l["b"])) and l["a"] in idx and l["b"] in idx]
    stars = [[round(p["x"], 1), round(p["y"], 1), p.get("tier") or 0] for p in perks]
    return {"source": "%s v%d (geometry only)" % (source, tree["v"]), "stars": stars, "lines": lines}


def text(tree: dict, source: str = "dev/perks data/dungeontrain/perks/tree.json") -> str:
    return json.dumps(sky(tree, source), separators=(",", ":")) + "\n"


def write(tree_path: Path = TREE, out: Path = SKY) -> bool:
    """Write sky.json from the tree; True when it changed."""
    new = text(json.loads(tree_path.read_text()))
    if out.exists() and out.read_text() == new:
        return False
    out.write_text(new)
    return True


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--tree", type=Path, default=TREE)
    a = ap.parse_args()
    print(f"{SKY.relative_to(REPO)} {'updated' if write(a.tree) else 'already up to date'}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

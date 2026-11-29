"""Apply the 3D Engine Star editor's Save to tree.json: star positions and lifts only.

Pure (text in, text out) so it can be tested without a server. ``serve.py`` calls :func:`apply` for
``PUT /api/dp-relay/perks/positions`` with the body ``{"base": <hash>, "perks": {id: {"x", "y", "lift"}}}``.

- ``base`` is :func:`tree_hash` of the tree.json the page loaded. A different file on disk now (another
  Save, a git pull, a hand edit) refuses the save, so a stale tab never overwrites newer work.
- Only ``x``, ``y`` and ``lift`` of the named perks change; every other byte of the file is kept.
  A lift of 0 is written as no field. The root never moves.
"""
from __future__ import annotations

import hashlib
import json
import math

SIZE = 800.0
MAX_LIFT = 400.0  # PerkTreeLoader.MAX_LIFT
ROOT = "root"
FIELDS = ("x", "y", "lift")


class Refused(ValueError):
    """The save can't be applied; the message says why (shown on the page)."""


def tree_hash(raw: bytes) -> str:
    """The stamp the editors key drafts and saves on (serve.py hands it out as ``savedAt``)."""
    return hashlib.sha256(raw).hexdigest()[:16]


def dump(tree: dict) -> str:
    """tree.json's own formatting (tree-from-editor.py writes it the same way)."""
    return json.dumps(tree, indent=1, ensure_ascii=False) + "\n"


def _number(value, what: str, low: float, high: float) -> float:
    if isinstance(value, bool) or not isinstance(value, (int, float)) or not math.isfinite(value):
        raise Refused(f"{what} is not a number")
    if not low <= value <= high:
        raise Refused(f"{what} is outside {low:g}..{high:g}")
    return round(float(value), 1)  # tree.json's own precision


def _moved(perk: dict, change: dict) -> dict:
    """A copy of ``perk`` with the change applied, ``lift`` kept right after ``y`` (as the converter writes it)."""
    pid = perk["id"]
    unknown = set(change) - set(FIELDS)
    if unknown:
        raise Refused(f"{pid}: can't change {', '.join(sorted(unknown))}")
    x = _number(change.get("x", perk["x"]), f"{pid} x", 0.0, SIZE)
    y = _number(change.get("y", perk["y"]), f"{pid} y", 0.0, SIZE)
    lift = _number(change.get("lift", perk.get("lift", 0.0)), f"{pid} lift", -MAX_LIFT, MAX_LIFT)
    out: dict = {}
    for key, value in perk.items():
        if key == "lift":
            continue
        out[key] = x if key == "x" else y if key == "y" else value
        if key == "y" and lift:
            out["lift"] = lift
    return out


def apply(raw: bytes, base: str, changes: dict) -> tuple[str, bool]:
    """The new tree.json text, and whether any star's x/y changed (then the nap sky needs regenerating)."""
    if not isinstance(base, str) or base != tree_hash(raw):
        raise Refused("tree.json changed since this page loaded it; press Reload to load it (moves not yet saved here are dropped)")
    if not isinstance(changes, dict) or not changes:
        raise Refused("nothing to save")
    tree = json.loads(raw)
    by_id = {p["id"]: p for p in tree["perks"]}
    for pid, change in changes.items():
        if pid == ROOT:
            raise Refused("The Engine stays at the centre")
        if pid not in by_id:
            raise Refused(f"no perk {pid!r} in tree.json")
        if not isinstance(change, dict):
            raise Refused(f"{pid}: change is not an object")
    perks = [_moved(p, changes[p["id"]]) if p["id"] in changes else p for p in tree["perks"]]
    xy_changed = any((n["x"], n["y"]) != (o["x"], o["y"]) for n, o in zip(perks, tree["perks"]))
    return dump({**tree, "perks": perks}), xy_changed

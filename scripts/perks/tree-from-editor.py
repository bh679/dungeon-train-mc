#!/usr/bin/env python3
"""Turn the constellation editor's JSON into the mod's bundled perks tree.

    python3 scripts/perks/tree-from-editor.py <editor.json> [--out src/main/resources/data/dungeontrain/perks/tree.json]
                                                           [--lang en_us-fragment.json] [--check]

The editor (docs/design/perks-constellation.html on the perk-list branch; the same JSON its "copy JSON"
button gives and the site's publish box takes) ids perks by generated slugs ("c7r1k0"). The game keys
everything by hand-written kebab ids (perks/PerkRegistry). A perk whose id is already in the tree at
`--out` keeps it (so a rename in the editor never cuts a perk off from its code and lang keys); any other
perk gets `id` = kebab of its name, with OVERRIDES for the spellings the registry chose. Links are
rewritten to those ids. A perk's Engine Star `lift` (set in the 3D editor, scripts/perks/editor/engine-star/)
and own 3D place `at3d` are kept: the 2D editor doesn't know them, so they are carried over from the tree at `--out` unless the editor sent
one. Editor-only fields
(`work`, `dev`, `reviewed`, `cost` prose, `savedAt`) are dropped; `point` (the per-point effect line) is
kept. `--check` exits 1 when the committed tree differs from what this run would write.

Positions stay in the editor's 800 x 800 space, centre 400,400: the menu draws them as they are.
"""
from __future__ import annotations

import argparse
import json
import math
import re
import sys
from pathlib import Path

OVERRIDES = {
    "Stackable BookQill": "stackable-book-quill",
    "Stackable Book and Quill": "stackable-book-quill",  # the game's name, when the local editor re-saves tree.json
    "Gift liveEye": "gift-live-eye",
    "Shared Arua": "aura",
    "Shared Aura": "aura",
    "Heal Friends": "share-hearts",
}
# Perks taken out of the game: dropped with their links even while the editor still has them.
REMOVED = {"gift-live-eye"}
# Names the game shows differently from the editor (the editor keeps its own spelling).
NAMES = {
    "stackable-book-quill": "Stackable Book and Quill",
    "aura": "Aura",
    "share-hearts": "Share Hearts",
    "fav-author": "Favourite Author",
}
ROOT = "root"
CENTRE = 400.0

# What a tree may hold. PerkTreeLoader.parse checks the same shape in the game (and CI); these run first, in
# the local editor's Save and on a site draft, so a bad value never reaches a commit. Caps are well above
# what the tree uses (longest name 24, desc 249) and only stop junk.
PERK_ID = re.compile(r"^[a-z0-9]+(-[a-z0-9]+)*$")
CLASS_ID = re.compile(r"^[A-Za-z0-9_-]{1,32}$")
COLOUR = re.compile(r"^#[0-9A-Fa-f]{6}$")
MAX_ID, MAX_NAME, MAX_DESC, MAX_POINT = 64, 64, 2000, 500
MAX_PERKS, MAX_LINKS, MAX_CLASSES = 1000, 4000, 64
MAX_OFFSET = 1000.0  # x/y: editor space is 800 x 800 round CENTRE; allow some slack off its edge
MAX_LIFT = 400.0     # PerkTreeLoader.MAX_LIFT, for lift and each at3d value
MIN_TIER, MAX_TIER = 1, 3  # PerkDef


def _bad(msg: str) -> SystemExit:
    return SystemExit(f"bad tree: {msg}")


def _number(v: object, what: str) -> float:
    """A finite JSON number (bools and strings refused)."""
    if isinstance(v, bool) or not isinstance(v, (int, float)) or not math.isfinite(v):
        raise _bad(f"{what} is not a finite number: {v!r}")
    return float(v)


def _text(v: object, what: str, cap: int, required: bool = False) -> str:
    if not isinstance(v, str):
        raise _bad(f"{what} is not text: {v!r}")
    if required and not v.strip():
        raise _bad(f"{what} is empty")
    if len(v) > cap:
        raise _bad(f"{what} is longer than {cap} characters")
    return v


def validate(tree: dict) -> dict:
    """Refuse a tree.json-form tree with a value of the wrong type or out of range; returns it unchanged."""
    if not isinstance(tree, dict):
        raise _bad("not an object")
    classes, perks, links = tree.get("classes"), tree.get("perks"), tree.get("links")
    if not isinstance(classes, list) or not isinstance(perks, list) or not isinstance(links, list):
        raise _bad("classes, perks and links must be lists")
    if len(classes) > MAX_CLASSES or len(perks) > MAX_PERKS or len(links) > MAX_LINKS:
        raise _bad("too many classes, perks or links")
    class_ids = set()
    for c in classes:
        if not isinstance(c, dict) or not isinstance(c.get("id"), str) or not CLASS_ID.match(c["id"]):
            raise _bad(f"bad class id in {c!r}"[:200])
        _text(c.get("name"), f"class {c['id']} name", MAX_NAME, required=True)
        if not isinstance(c.get("color"), str) or not COLOUR.match(c["color"]):
            raise _bad(f"class {c['id']} colour is not #rrggbb: {c.get('color')!r}")
        class_ids.add(c["id"])
    ids = set()
    for p in perks:
        if not isinstance(p, dict):
            raise _bad("a perk is not an object")
        pid = p.get("id")
        if not isinstance(pid, str) or len(pid) > MAX_ID or not (pid == ROOT or PERK_ID.match(pid)):
            raise _bad(f"perk id is not kebab-case: {pid!r} (name {p.get('name')!r})"[:200])
        if pid in ids:
            raise _bad(f"duplicate perk id {pid!r}")
        ids.add(pid)
        cls = p.get("cls")
        if cls is not None and (not isinstance(cls, str) or cls not in class_ids):
            raise _bad(f"perk {pid} has no known class: {cls!r}")
        _text(p.get("name"), f"perk {pid} name", MAX_NAME, required=True)
        _text(p.get("desc", ""), f"perk {pid} desc", MAX_DESC)
        if "point" in p:
            _text(p["point"], f"perk {pid} point", MAX_POINT)
        for axis in ("x", "y"):
            if abs(_number(p.get(axis), f"perk {pid} {axis}") - CENTRE) > MAX_OFFSET:
                raise _bad(f"perk {pid} {axis} is off the map")
        if "lift" in p and abs(_number(p["lift"], f"perk {pid} lift")) > MAX_LIFT:
            raise _bad(f"perk {pid} lift out of range")
        if "at3d" in p:
            own = p["at3d"]
            if not isinstance(own, list) or len(own) != 3:
                raise _bad(f"perk {pid} at3d is not [east, up, south]")
            if any(abs(_number(v, f"perk {pid} at3d")) > MAX_LIFT for v in own):
                raise _bad(f"perk {pid} at3d out of range")
        if pid != ROOT:
            tier = p.get("tier")
            if isinstance(tier, bool) or not isinstance(tier, int) or not MIN_TIER <= tier <= MAX_TIER:
                raise _bad(f"perk {pid} tier out of range: {tier!r}")
    for l in links:
        if not isinstance(l, dict) or l.get("a") not in ids or l.get("b") not in ids:
            raise _bad(f"link to an unknown perk: {l!r}"[:200])
        if l.get("kind", "req") not in ("req", "cross") or not isinstance(l.get("oneWay", False), bool):
            raise _bad(f"bad link kind/oneWay: {l!r}"[:200])
    return tree


def kebab(name: str) -> str:
    s = re.sub(r"[^A-Za-z0-9]+", "-", name.strip()).strip("-").lower()
    return re.sub(r"-+", "-", s)


def perk_id(p: dict, known: frozenset[str] = frozenset()) -> str:
    """The game id for an editor perk. A perk the tree already has keeps its id, so renaming it in the
    editor never cuts it off from its code, lang keys or saved points; only a new perk (an editor slug
    or random id) gets an id made from its name."""
    if not isinstance(p, dict) or not isinstance(p.get("id"), str) or not isinstance(p.get("name"), str):
        raise _bad("a perk has no text id or name")
    if p["id"] == ROOT:
        return ROOT
    if p["id"] in known:
        return p["id"]
    return OVERRIDES.get(p["name"].strip(), kebab(p["name"]))


def known_ids(tree_path: Path) -> frozenset[str]:
    """Ids in the tree already on disk (empty when there is none yet)."""
    if not tree_path.exists():
        return frozenset()
    return frozenset(p["id"] for p in json.loads(tree_path.read_text())["perks"])


def known_lifts(tree_path: Path) -> dict[str, float]:
    """Each perk's Engine Star lift in the tree already on disk (perks without one are left out)."""
    if not tree_path.exists():
        return {}
    return {p["id"]: float(p["lift"]) for p in json.loads(tree_path.read_text())["perks"] if p.get("lift")}


def known_at3d(tree_path: Path) -> dict[str, list]:
    """Each perk's own 3D Engine Star place in the tree already on disk (perks without one are left out)."""
    if not tree_path.exists():
        return {}
    return {p["id"]: p["at3d"] for p in json.loads(tree_path.read_text())["perks"] if p.get("at3d") is not None}


def convert(editor: dict, known: frozenset[str] = frozenset(), lifts: dict[str, float] | None = None,
            at3d: dict[str, list] | None = None) -> dict:
    lifts = lifts or {}
    at3d = at3d or {}
    model = json.loads(editor["json"]) if isinstance(editor.get("json"), str) else editor
    if not isinstance(model, dict) or not all(isinstance(model.get(k), list) for k in ("perks", "links", "classes")):
        raise _bad("perks, links and classes must be lists")
    ids: dict[str, str] = {}
    perks = []
    for p in model["perks"]:
        pid = perk_id(p, known)
        if pid in REMOVED:
            continue
        if pid in ids.values():
            raise SystemExit(f"duplicate id {pid!r} (name {p['name']!r})")
        ids[p["id"]] = pid
        # NAMES maps the design editor's spellings; a perk already in the tree keeps whatever name it was given.
        name = p["name"].strip() if p["id"] in known else NAMES.get(pid, p["name"].strip())
        if p.get("cls") is not None and not isinstance(p["cls"], str):
            raise _bad(f"perk {pid} has no known class: {p['cls']!r}"[:200])
        desc = _text(p.get("desc") or "", f"perk {pid} desc", MAX_DESC)
        out = {"id": pid, "cls": p.get("cls"), "name": name, "desc": desc.strip(),
               "x": _number(p.get("x"), f"perk {pid} x"), "y": _number(p.get("y"), f"perk {pid} y")}
        lift = _number(p["lift"], f"perk {pid} lift") if p.get("lift") is not None else lifts.get(pid, 0.0)
        if lift and pid != ROOT:
            out["lift"] = lift
        own = p["at3d"] if "at3d" in p else at3d.get(pid)
        if own is not None and pid != ROOT:
            if not isinstance(own, list):
                raise _bad(f"perk {pid} at3d is not a list")
            out["at3d"] = [_number(v, f"perk {pid} at3d") for v in own]
        if pid != ROOT:
            tier = p.get("tier") or (3 if p.get("cap") else 1)
            if isinstance(tier, str) and tier.strip().isdigit():
                tier = int(tier)
            if isinstance(tier, bool) or not isinstance(tier, (int, float)) or tier != int(tier):
                raise _bad(f"perk {pid} tier is not a whole number: {tier!r}")
            out["tier"] = int(tier)
        if p.get("point"):
            out["point"] = _text(p["point"], f"perk {pid} point", MAX_POINT).strip()
        perks.append(out)
    links = []
    seen = set()
    for l in model["links"]:
        if not isinstance(l, dict) or not isinstance(l.get("a"), str) or not isinstance(l.get("b"), str):
            raise _bad(f"bad link {l!r}"[:200])
        a, b = ids.get(l["a"]), ids.get(l["b"])
        if not a or not b or a == b:
            continue
        key = (a, b, l.get("kind", "req"))
        if key in seen:
            continue
        seen.add(key)
        links.append({"a": a, "b": b, "kind": "cross" if l.get("kind") == "cross" else "req", "oneWay": bool(l.get("oneWay"))})
    used = {p["cls"] for p in perks if p.get("cls")}
    if not all(isinstance(c, dict) and {"id", "name", "color"} <= c.keys() for c in model["classes"]):
        raise _bad("a class needs an id, name and color")
    classes = [{"id": c["id"], "name": c["name"], "color": c["color"]} for c in model["classes"] if c["id"] in used]
    v = model.get("v", 0)
    if isinstance(v, bool) or not isinstance(v, int) or v < 0:
        raise _bad(f"v is not a whole number: {v!r}")
    return validate({"v": v, "classes": classes, "perks": perks, "links": links})


def lang_fragment(tree: dict) -> dict:
    out = {}
    for p in tree["perks"]:
        if p["id"] == ROOT:
            continue
        out[f"perk.dungeontrain.{p['id']}.name"] = p["name"]
        # .desc is not written: the player text lives in en_us.json, hand-written. The tree's desc is
        # the editor's design note and stays in tree.json only.
        if p.get("point"):
            out[f"perk.dungeontrain.{p['id']}.point"] = p["point"]
    for c in tree["classes"]:
        out[f"perk.dungeontrain.class.{c['id']}"] = c["name"]
    return out


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("editor_json")
    ap.add_argument("--out", default="src/main/resources/data/dungeontrain/perks/tree.json")
    ap.add_argument("--lang", help="write the per-perk lang keys (an en_us fragment) here")
    ap.add_argument("--check", action="store_true")
    a = ap.parse_args()
    out = Path(a.out)
    tree = convert(json.loads(Path(a.editor_json).read_text()), known_ids(out), known_lifts(out), known_at3d(out))
    text = json.dumps(tree, indent=1, ensure_ascii=False) + "\n"
    if a.check:
        if not out.exists() or out.read_text() != text:
            print(f"{out} is out of date; rerun tree-from-editor.py", file=sys.stderr)
            return 1
        print("tree.json up to date")
        return 0
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(text)
    print(f"wrote {out}: {len(tree['perks'])} perks, {len(tree['links'])} links, {len(tree['classes'])} classes")
    if a.lang:
        Path(a.lang).write_text(json.dumps(lang_fragment(tree), indent=2, ensure_ascii=False) + "\n")
        print(f"wrote {a.lang}")
    return 0


if __name__ == "__main__":
    sys.exit(main())

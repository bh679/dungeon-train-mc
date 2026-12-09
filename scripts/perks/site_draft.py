#!/usr/bin/env python3
"""Turn the owner's site edit of the perks constellation into a tree.json change.

    python3 scripts/perks/site_draft.py fetch <draft-id> --out draft.json   # relay -> {tree, base}
    python3 scripts/perks/site_draft.py apply draft.json [--tree tree.json]  # 3-way merge into tree.json
    python3 scripts/perks/site_draft.py report <draft-id> <pr-url>           # tell the relay the PR

An owner's Save on the website (dp-relay perks-routes.js) never writes the game's tree: anything it
changes in names, text, tiers, classes, links or positions is kept as one draft, together with the
tree.json it was made against (`base`). .github/workflows/perks-tree-from-site.yml runs this to put it
in a PR. The draft goes through tree-from-editor.py's `convert` (the same ids, OVERRIDES and REMOVED the
local editor's Save uses), then a field-level 3-way merge applies only what the site changed (base ->
draft) onto tree.json as it is now, so a change that reached main while the draft waited is kept.

`fetch` and `report` need PERKS_SYNC_TOKEN. Stdlib only.
"""

from __future__ import annotations

import argparse
import importlib.util
import json
import os
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import relay_sync  # noqa: E402

TREE = relay_sync.TREE
DRAFT_ID = re.compile(r"^[0-9a-f]{24}$")
# Only a PR on this repo, never one elsewhere. This does NOT stop a fork's PR: that one's URL is on this repo
# too. perks-tree-from-site.yml keeps those out by picking only a PR whose head is in this repo; keep that.
REPO = "bh679/dungeon-train-mc"
PR_URL = re.compile(r"^https://github\.com/" + re.escape(REPO) + r"/pull/\d{1,7}$")
# The converter's key order for a perk (the 3D editor's lift and at3d right after y); anything else a perk
# carries goes after, sorted.
PERK_KEYS = ("id", "cls", "name", "desc", "x", "y", "lift", "at3d", "tier", "point")

_spec = importlib.util.spec_from_file_location("tree_from_editor", HERE / "tree-from-editor.py")
CONVERTER = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(CONVERTER)


def _ordered(p: dict) -> dict:
    keys = [k for k in PERK_KEYS if k in p] + sorted(k for k in p if k not in PERK_KEYS)
    return {k: p[k] for k in keys}


def _merge_fields(base: dict | None, mine: dict, theirs: dict) -> dict:
    """Per field: the site's value where the site changed it (vs base), else main's."""
    if base is None:
        return dict(mine)
    out = {}
    for k in list(theirs) + [k for k in mine if k not in theirs] + [k for k in base if k not in theirs and k not in mine]:
        b, m, t = base.get(k), mine.get(k), theirs.get(k)
        v = m if m != b else t
        if v is not None or (k in theirs and m == b):
            out[k] = v
    return out


def _link_key(link: dict) -> tuple:
    return (link["a"], link["b"], link.get("kind", "req"), bool(link.get("oneWay")))


def three_way(base: dict, mine: dict, theirs: dict) -> dict:
    """Apply base -> mine onto theirs. All three are in tree.json form (game ids)."""
    B = {p["id"]: p for p in base["perks"]}
    D = {p["id"]: p for p in mine["perks"]}
    perks = []
    seen = set()
    for t in theirs["perks"]:
        pid = t["id"]
        seen.add(pid)
        if pid in B and pid not in D:
            continue  # removed on the site
        if pid in D:
            perks.append(_ordered(_merge_fields(B.get(pid), D[pid], t)))
        else:
            perks.append(t)  # added on main, or untouched
    for pid, p in D.items():
        if pid not in seen and pid not in B:
            perks.append(_ordered(p))  # added on the site
    ids = {p["id"] for p in perks}

    bl, dl = {_link_key(l) for l in base["links"]}, {_link_key(l) for l in mine["links"]}
    dropped, added = bl - dl, dl - bl
    links, have = [], set()
    for l in theirs["links"] + [l for l in mine["links"] if _link_key(l) in added]:
        k = _link_key(l)
        if k in dropped or k in have or l["a"] not in ids or l["b"] not in ids:
            continue
        have.add(k)
        links.append({"a": l["a"], "b": l["b"], "kind": k[2], "oneWay": k[3]})

    BC = {c["id"]: c for c in base["classes"]}
    DC = {c["id"]: c for c in mine["classes"]}
    classes = [_merge_fields(BC.get(c["id"]), DC[c["id"]], c) if c["id"] in DC else c for c in theirs["classes"]]
    classes += [c for cid, c in DC.items() if cid not in {x["id"] for x in theirs["classes"]}]
    used = {p.get("cls") for p in perks if p.get("cls")}
    classes = [{"id": c["id"], "name": c["name"], "color": c["color"]} for c in classes if c["id"] in used]

    return {"v": max(int(theirs.get("v", 0)), int(mine.get("v", 0))), "classes": classes, "perks": perks, "links": links}


def apply(draft: dict, theirs: dict) -> dict:
    """The tree.json to commit for a relay draft {tree, base} against main's tree."""
    base = draft.get("base") or theirs
    known = frozenset(p["id"] for p in base["perks"]) | frozenset(p["id"] for p in theirs["perks"])
    # The site doesn't know the 3D Engine Star's lift / at3d: carried over from the tree it was shown, so a
    # site edit leaves them as they are (and one the site does send still wins).
    lifts = {p["id"]: float(p["lift"]) for p in base["perks"] if p.get("lift")}
    at3d = {p["id"]: p["at3d"] for p in base["perks"] if p.get("at3d") is not None}
    mine = CONVERTER.convert(draft["tree"], known, lifts, at3d)
    # The site keeps `v` from the tree it showed; the converter's REMOVED/OVERRIDES already applied.
    return CONVERTER.validate(three_way(CONVERTER.convert(base, known, lifts, at3d), mine, theirs))


def dump(tree: dict) -> str:
    return json.dumps(tree, indent=1, ensure_ascii=False) + "\n"


def _token() -> str:
    t = os.environ.get("PERKS_SYNC_TOKEN", "").strip()
    if not t:
        raise SystemExit("PERKS_SYNC_TOKEN is not set")
    return t


def fetch(draft_id: str, request=relay_sync._request) -> dict:
    if not DRAFT_ID.match(draft_id):
        raise SystemExit(f"bad draft id {draft_id!r}")
    status, body = request("GET", f"{relay_sync.relay_base()}/perks/source/draft/{draft_id}", None,
                           {"Authorization": f"Bearer {_token()}"})
    if status == 404:
        raise SystemExit("that draft is no longer the pending one (a newer save replaced it); nothing to do")
    if status != 200:
        raise SystemExit(f"relay answered {status} {body[:300]!r}")
    out = json.loads(body)
    return {"tree": out["tree"], "base": out.get("base")}


def report(draft_id: str, pr_url: str, request=relay_sync._request) -> None:
    if not DRAFT_ID.match(draft_id) or not PR_URL.match(pr_url):
        raise SystemExit("bad draft id or PR url")
    status, body = request("POST", f"{relay_sync.relay_base()}/perks/source/draft/{draft_id}/pr",
                           json.dumps({"pr": pr_url}).encode(),
                           {"Authorization": f"Bearer {_token()}", "Content-Type": "application/json"})
    if status not in (200, 409):  # 409: a newer save replaced the draft; its own run reports
        raise SystemExit(f"relay answered {status} {body[:300]!r}")


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)
    f = sub.add_parser("fetch"); f.add_argument("draft_id"); f.add_argument("--out", type=Path, required=True)
    a_ = sub.add_parser("apply"); a_.add_argument("draft", type=Path); a_.add_argument("--tree", type=Path, default=TREE)
    r = sub.add_parser("report"); r.add_argument("draft_id"); r.add_argument("pr_url")
    a = ap.parse_args()
    if a.cmd == "fetch":
        a.out.write_text(json.dumps(fetch(a.draft_id)))
        print(f"fetched draft {a.draft_id}")
    elif a.cmd == "apply":
        theirs = json.loads(a.tree.read_text())
        text = dump(apply(json.loads(a.draft.read_text()), theirs))
        changed = text != a.tree.read_text()
        a.tree.write_text(text)
        print("tree.json changed" if changed else "no change to tree.json")
    else:
        report(a.draft_id, a.pr_url)
        print(f"told the relay: {a.pr_url}")
    return 0


if __name__ == "__main__":
    sys.exit(main())

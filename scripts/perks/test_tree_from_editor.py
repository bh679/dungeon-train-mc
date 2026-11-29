#!/usr/bin/env python3
"""Tests for tree-from-editor.py: saving the perks editor must never cut a perk off from its id.

Run: python3 scripts/perks/test_tree_from_editor.py   (or via pytest). Stdlib only.

The game keys a perk's code, lang keys and saved points on its id, so a Save that rebuilt an id from a
renamed perk (Stack Soups -> "stack-soups" instead of "hunger") silently turned the perk into an
unbuilt "Coming soon" one. These tests pin that ids already in the tree survive a round trip.
"""

from __future__ import annotations

import importlib.util
import json
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[1]
TREE = REPO / "src/main/resources/data/dungeontrain/perks/tree.json"

_spec = importlib.util.spec_from_file_location("tree_from_editor", HERE / "tree-from-editor.py")
MOD = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(MOD)


def _ids(tree: dict) -> list[str]:
    return [p["id"] for p in tree["perks"]]


def _links(tree: dict) -> set[tuple]:
    return {(l["a"], l["b"], l["kind"], l["oneWay"]) for l in tree["links"]}


class RoundTripTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tree = json.loads(TREE.read_text())
        self.known = MOD.known_ids(TREE)

    def test_committed_tree_round_trips_unchanged(self) -> None:
        out = MOD.convert(self.tree, self.known)
        self.assertEqual(_ids(out), _ids(self.tree))
        self.assertEqual(_links(out), _links(self.tree))
        self.assertEqual(json.dumps(out, indent=1, ensure_ascii=False) + "\n", TREE.read_text())

    def test_renamed_perk_keeps_its_id_and_links(self) -> None:
        edited = json.loads(json.dumps(self.tree))
        target = next(p for p in edited["perks"] if p["id"] != MOD.ROOT)
        target["name"] = "A Completely New Name"
        out = MOD.convert(edited, self.known)
        self.assertEqual(_ids(out), _ids(self.tree))
        self.assertEqual(_links(out), _links(self.tree))
        self.assertEqual(next(p for p in out["perks"] if p["id"] == target["id"])["name"], "A Completely New Name")

    def test_server_stamp_is_dropped(self) -> None:
        stamped = {**self.tree, "savedAt": "0123456789abcdef"}
        self.assertNotIn("savedAt", MOD.convert(stamped, self.known))


class LiftTest(unittest.TestCase):
    """The 2D editor doesn't know a perk's Engine Star lift; its Save must not wipe the one on disk."""

    def setUp(self) -> None:
        # as the 2D editor sends it: no lifts (it doesn't know them)
        self.tree = json.loads(TREE.read_text())
        for p in self.tree["perks"]:
            p.pop("lift", None)
            p.pop("at3d", None)
        self.known = MOD.known_ids(TREE)
        self.pid = next(p["id"] for p in self.tree["perks"] if p["id"] != MOD.ROOT)

    def test_lift_on_disk_survives_an_editor_save_without_it(self) -> None:
        out = MOD.convert(self.tree, self.known, {self.pid: -42.5})
        perk = next(p for p in out["perks"] if p["id"] == self.pid)
        self.assertEqual(perk["lift"], -42.5)
        self.assertEqual(list(perk)[:7], ["id", "cls", "name", "desc", "x", "y", "lift"])

    def test_editor_lift_wins_and_zero_is_dropped(self) -> None:
        edited = json.loads(json.dumps(self.tree))
        next(p for p in edited["perks"] if p["id"] == self.pid)["lift"] = 0
        out = MOD.convert(edited, self.known, {self.pid: 30.0})
        self.assertNotIn("lift", next(p for p in out["perks"] if p["id"] == self.pid))

    def test_own_3d_place_on_disk_survives_an_editor_save_without_it(self) -> None:
        out = MOD.convert(self.tree, self.known, {}, {self.pid: [1, -2, 3]})
        perk = next(p for p in out["perks"] if p["id"] == self.pid)
        self.assertEqual(perk["at3d"], [1.0, -2.0, 3.0])

    def test_root_never_gets_a_lift(self) -> None:
        out = MOD.convert(self.tree, self.known, {MOD.ROOT: 10.0})
        self.assertNotIn("lift", out["perks"][0])


class NewPerkTest(unittest.TestCase):
    TREE = {
        "v": 1,
        "classes": [{"id": "c1", "name": "Tank", "color": "#e8956a"}],
        "perks": [
            {"id": "root", "cls": None, "name": "The Engine", "desc": "", "x": 400, "y": 400},
            {"id": "health", "cls": "c1", "name": "Health", "desc": "", "x": 460, "y": 486, "tier": 1},
            {"id": "pk3x9a", "cls": "c1", "name": "Iron Skin", "desc": "", "x": 480, "y": 500, "tier": 2},
            {"id": "c1r1k0", "cls": "c1", "name": "Stack Soups", "desc": "", "x": 490, "y": 520, "tier": 2},
        ],
        "links": [{"a": "health", "b": "pk3x9a", "kind": "req", "oneWay": True}],
    }

    def test_new_perk_gets_a_name_id_and_its_links_follow(self) -> None:
        out = MOD.convert(self.TREE, frozenset({"root", "health"}))
        self.assertEqual(_ids(out), ["root", "health", "iron-skin", "stack-soups"])
        self.assertEqual(_links(out), {("health", "iron-skin", "req", True)})

    def test_with_no_tree_on_disk_ids_come_from_names(self) -> None:
        self.assertEqual(_ids(MOD.convert(self.TREE))[1:3], ["health", "iron-skin"])


if __name__ == "__main__":
    unittest.main()

#!/usr/bin/env python3
"""Tests for positions.py: the 3D Engine Star editor's Save may touch only the stars it moved.

Run: python3 scripts/perks/editor/test_positions.py   Stdlib only.
"""
from __future__ import annotations

import json
import sys
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import positions as P  # noqa: E402

TREE = HERE.parents[2] / "src/main/resources/data/dungeontrain/perks/tree.json"


class ApplyTest(unittest.TestCase):
    def setUp(self) -> None:
        # the live tree with its lifts and 3D places taken off, so each test starts from plain x/y stars
        tree = json.loads(TREE.read_bytes())
        for p in tree["perks"]:
            p.pop("lift", None)
            p.pop("at3d", None)
        self.raw = P.dump(tree).encode()
        self.base = P.tree_hash(self.raw)
        self.tree = json.loads(self.raw)
        self.pid = next(p["id"] for p in self.tree["perks"] if p["id"] != P.ROOT)

    def perk(self, text: str, pid: str) -> dict:
        return next(p for p in json.loads(text)["perks"] if p["id"] == pid)

    def test_committed_tree_is_in_tree_json_format(self) -> None:
        raw = TREE.read_bytes()
        self.assertEqual(P.dump(json.loads(raw)), raw.decode())

    def test_moves_only_the_named_star(self) -> None:
        text, xy = P.apply(self.raw, self.base, {self.pid: {"x": 123.456, "y": 654.321, "lift": -20}})
        self.assertTrue(xy)
        moved = self.perk(text, self.pid)
        self.assertEqual((moved["x"], moved["y"], moved["lift"]), (123.5, 654.3, -20.0))
        old = next(p for p in self.tree["perks"] if p["id"] == self.pid)
        self.assertEqual({k: v for k, v in moved.items() if k not in P.FIELDS}, {k: v for k, v in old.items() if k not in P.FIELDS})
        self.assertEqual(list(moved)[:7], ["id", "cls", "name", "desc", "x", "y", "lift"])
        after = json.loads(text)
        self.assertEqual(after["links"], self.tree["links"])
        self.assertEqual(after["classes"], self.tree["classes"])
        others = [p for p in after["perks"] if p["id"] != self.pid]
        self.assertEqual(others, [p for p in self.tree["perks"] if p["id"] != self.pid])

    def test_lift_only_does_not_need_a_sky_regen_and_zero_lift_is_no_field(self) -> None:
        text, xy = P.apply(self.raw, self.base, {self.pid: {"lift": 15}})
        self.assertFalse(xy)
        self.assertEqual(self.perk(text, self.pid)["lift"], 15.0)
        again, _ = P.apply(text.encode(), P.tree_hash(text.encode()), {self.pid: {"lift": 0}})
        self.assertNotIn("lift", self.perk(again, self.pid))
        self.assertEqual(again, self.raw.decode())

    def test_own_3d_place_is_set_kept_and_cleared(self) -> None:
        text, xy = P.apply(self.raw, self.base, {self.pid: {"at3d": [10.04, -20, 399.96]}})
        self.assertFalse(xy)
        perk = self.perk(text, self.pid)
        self.assertEqual(perk["at3d"], [10.0, -20.0, 400.0])
        self.assertEqual(list(perk)[:6], ["id", "cls", "name", "desc", "x", "y"])
        self.assertEqual(list(perk)[6], "at3d")
        moved, _ = P.apply(text.encode(), P.tree_hash(text.encode()), {self.pid: {"x": 300}})
        self.assertEqual(self.perk(moved, self.pid)["at3d"], [10.0, -20.0, 400.0], "a flat-map move keeps at3d")
        cleared, _ = P.apply(text.encode(), P.tree_hash(text.encode()), {self.pid: {"at3d": None}})
        self.assertEqual(cleared, self.raw.decode())

    def test_stale_page_is_refused(self) -> None:
        with self.assertRaisesRegex(P.Refused, "changed since"):
            P.apply(self.raw, "0123456789abcdef", {self.pid: {"x": 1}})

    def test_bad_input_is_refused(self) -> None:
        bad = [
            {P.ROOT: {"x": 1}},
            {"no-such-perk": {"x": 1}},
            {self.pid: {"x": -1}},
            {self.pid: {"y": 800.5}},
            {self.pid: {"lift": 401}},
            {self.pid: {"x": "12"}},
            {self.pid: {"x": True}},
            {self.pid: {"x": float("nan")}},
            {self.pid: {"tier": 3}},
            {self.pid: {"at3d": [1, 2]}},
            {self.pid: {"at3d": [1, 2, 401]}},
            {self.pid: {"at3d": "here"}},
            {self.pid: 5},
            {},
        ]
        for changes in bad:
            with self.subTest(changes=changes), self.assertRaises(P.Refused):
                P.apply(self.raw, self.base, changes)


class PresetTest(unittest.TestCase):
    """Every 3D editor preset (engine-star/presets, made by gen-presets.mjs) must save cleanly onto tree.json."""

    def test_every_preset_saves(self) -> None:
        raw = TREE.read_bytes()
        names = [p for p in json.loads((HERE / "engine-star/presets/index.json").read_text())]
        self.assertEqual([p["choice"] for p in names], ["bands", "petals", "even", "dome", "steps", "wave"])
        ids = {p["id"] for p in json.loads(raw)["perks"]}
        for info in names:
            with self.subTest(preset=info["name"]):
                preset = json.loads((HERE / f"engine-star/presets/{info['name']}.json").read_text())
                self.assertEqual(set(preset["perks"]) | {P.ROOT}, ids,
                                 "preset is out of step with tree.json: rerun gen-presets.mjs")
                text, _ = P.apply(raw, P.tree_hash(raw), preset["perks"])
                self.assertEqual(info["problems"], [])
                for perk in json.loads(text)["perks"]:
                    if perk["id"] in preset["perks"] and info["family"] == "own3d":
                        self.assertIn("at3d", perk)


if __name__ == "__main__":
    unittest.main(verbosity=1)

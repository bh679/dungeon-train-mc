#!/usr/bin/env python3
"""Tests for relay_sync.py and site_draft.py: the perks page and tree.json can't drift apart.

Run: python3 scripts/perks/test_site_sync.py   (or via pytest). Stdlib only, no network.

The site's edits reach tree.json only as a PR built by site_draft.apply, which must apply exactly what the
site changed (base -> draft) onto main as it is now. These tests pin that a change that reached main while
a site draft waited is never reverted, and that the relay is asked about the same bytes the repo hashes.
"""

from __future__ import annotations

import copy
import hashlib
import json
import sys
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import relay_sync  # noqa: E402
import seed_overlay  # noqa: E402
import site_draft  # noqa: E402

BASE = {
    "v": 17,
    "classes": [{"id": "c9", "name": "Knight", "color": "#d9534f"}, {"id": "c3", "name": "Lover", "color": "#f08aa8"}],
    "perks": [
        {"id": "root", "cls": None, "name": "The Engine", "desc": "Start.", "x": 400.0, "y": 400.0},
        {"id": "damage", "cls": "c9", "name": "Damage", "desc": "+0.1 attack damage per rank.", "x": 485.5, "y": 461.0, "tier": 1},
        {"id": "crits", "cls": "c9", "name": "Crits", "desc": "1% crit.", "x": 500.0, "y": 480.0, "tier": 2},
        {"id": "share-hearts", "cls": "c3", "name": "Share Hearts", "desc": "Feed a friend.", "x": 300.0, "y": 300.0, "tier": 1},
    ],
    "links": [
        {"a": "root", "b": "damage", "kind": "req", "oneWay": False},
        {"a": "damage", "b": "crits", "kind": "req", "oneWay": False},
        {"a": "root", "b": "share-hearts", "kind": "req", "oneWay": False},
    ],
}


def site_view(tree: dict) -> dict:
    """What the page hands back on Save: the tree with its own fields on, normalised like perks-store.js."""
    t = copy.deepcopy(tree)
    for p in t["perks"]:
        p.update({"dev": "", "work": 4, "reviewed": False, "tier": p.get("tier", 1)})
    t["savedAt"] = "abc"
    return t


def perk(tree: dict, pid: str) -> dict | None:
    return next((p for p in tree["perks"] if p["id"] == pid), None)


class ThreeWayTest(unittest.TestCase):
    def test_no_site_change_is_no_change(self) -> None:
        out = site_draft.apply({"tree": site_view(BASE), "base": BASE}, BASE)
        self.assertEqual(site_draft.dump(out), site_draft.dump(BASE))

    def test_site_edit_applies_and_editor_fields_stay_out(self) -> None:
        draft = site_view(BASE)
        perk(draft, "damage")["desc"] = "+0.2 attack damage per rank."
        perk(draft, "damage")["dev"] = "check balance"
        out = site_draft.apply({"tree": draft, "base": BASE}, BASE)
        self.assertEqual(perk(out, "damage")["desc"], "+0.2 attack damage per rank.")
        self.assertNotIn("dev", perk(out, "damage"))
        self.assertNotIn("work", perk(out, "damage"))
        self.assertNotIn("tier", perk(out, "root"))
        self.assertEqual(out["v"], 17)

    def test_main_changes_made_while_the_draft_waited_survive(self) -> None:
        draft = site_view(BASE)
        perk(draft, "damage")["desc"] = "site text"
        main = copy.deepcopy(BASE)
        perk(main, "damage")["x"] = 490.0           # moved on main (same perk, other field)
        perk(main, "crits")["desc"] = "2% crit."    # reworded on main
        main["perks"].append({"id": "kill-buff", "cls": "c9", "name": "Kill Buff", "desc": "k", "x": 1.0, "y": 2.0, "tier": 3})
        main["links"].append({"a": "crits", "b": "kill-buff", "kind": "req", "oneWay": False})
        out = site_draft.apply({"tree": draft, "base": BASE}, main)
        self.assertEqual(perk(out, "damage")["desc"], "site text")
        self.assertEqual(perk(out, "damage")["x"], 490.0)
        self.assertEqual(perk(out, "crits")["desc"], "2% crit.")
        self.assertIsNotNone(perk(out, "kill-buff"))
        self.assertIn(("crits", "kill-buff"), {(l["a"], l["b"]) for l in out["links"]})

    def test_site_adds_removes_and_relinks(self) -> None:
        draft = site_view(BASE)
        draft["perks"] = [p for p in draft["perks"] if p["id"] != "crits"]
        draft["links"] = [l for l in draft["links"] if "crits" not in (l["a"], l["b"])]
        draft["perks"].append({"id": "pq04xyz", "cls": "c9", "name": "Kill Buff", "desc": "new", "x": 9, "y": 9, "tier": 3, "work": 4})
        draft["links"].append({"a": "damage", "b": "pq04xyz", "kind": "cross", "oneWay": True})
        out = site_draft.apply({"tree": draft, "base": BASE}, BASE)
        self.assertIsNone(perk(out, "crits"))
        self.assertIsNotNone(perk(out, "kill-buff"), "a new site perk gets the converter's kebab id")
        self.assertIn({"a": "damage", "b": "kill-buff", "kind": "cross", "oneWay": True}, out["links"])
        self.assertFalse(any("crits" in (l["a"], l["b"]) for l in out["links"]))

    def test_unused_class_is_dropped_and_renamed_class_applies(self) -> None:
        draft = site_view(BASE)
        draft["classes"][0]["name"] = "Paladin"
        out = site_draft.apply({"tree": draft, "base": BASE}, BASE)
        self.assertEqual(out["classes"][0]["name"], "Paladin")

    def test_removed_perk_on_the_site_list_is_dropped(self) -> None:
        draft = site_view(BASE)
        draft["perks"].append({"id": "gift-live-eye", "cls": "c9", "name": "Gift liveEye", "desc": "", "x": 0, "y": 0})
        out = site_draft.apply({"tree": draft, "base": BASE}, BASE)
        self.assertIsNone(perk(out, "gift-live-eye"))

    def test_the_real_tree_round_trips(self) -> None:
        real = json.loads(site_draft.TREE.read_text())
        out = site_draft.apply({"tree": site_view(real), "base": real}, real)
        self.assertEqual(site_draft.dump(out), site_draft.TREE.read_text())


class EngineStarFieldsTest(unittest.TestCase):
    """The 3D Engine Star's lift / at3d live only in tree.json: a site edit must never wipe them."""

    def lifted(self) -> dict:
        t = copy.deepcopy(BASE)
        perk(t, "damage")["lift"] = 42.5
        perk(t, "crits")["at3d"] = [10.0, -20.0, 30.0]
        return t

    def test_a_site_edit_that_drops_them_keeps_them(self) -> None:
        base = self.lifted()
        draft = site_view(base)
        for p in draft["perks"]:
            p.pop("lift", None)
            p.pop("at3d", None)
        perk(draft, "share-hearts")["name"] = "Share Love"
        out = site_draft.apply({"tree": draft, "base": base}, base)
        self.assertEqual(perk(out, "damage")["lift"], 42.5)
        self.assertEqual(perk(out, "crits")["at3d"], [10.0, -20.0, 30.0])
        self.assertEqual(perk(out, "share-hearts")["name"], "Share Love")

    def test_a_lift_changed_on_main_meanwhile_survives(self) -> None:
        base = self.lifted()
        main = copy.deepcopy(base)
        perk(main, "damage")["lift"] = -10.0
        out = site_draft.apply({"tree": site_view(base), "base": base}, main)
        self.assertEqual(perk(out, "damage")["lift"], -10.0)


class SeedOverlayTest(unittest.TestCase):
    def test_old_editor_slugs_map_to_game_ids_and_keep_their_notes(self) -> None:
        old = {"tree": {"classes": [], "links": [], "perks": [
            {"id": "c3r2k0", "name": "Heal Friends", "dev": "rank 2 regen", "work": 1, "reviewed": True, "x": 0, "y": 0},
            {"id": "c9r1k0", "name": "Damage", "work": 0, "x": 0, "y": 0},
            {"id": "p9pos00", "name": "Gift liveEye", "work": 4, "x": 0, "y": 0},
            {"id": "zzz", "name": "Never Built Here", "x": 0, "y": 0},
        ]}}
        rows, skipped = seed_overlay.overlay(old, BASE)
        self.assertEqual(rows, [{"id": "share-hearts", "dev": "rank 2 regen", "work": 1, "reviewed": True}, {"id": "damage", "work": 0}])
        self.assertEqual(len(skipped), 2)


class RelayTest(unittest.TestCase):
    def test_pr_number_from_a_squash_commit(self) -> None:
        self.assertEqual(relay_sync.pr_from_commit_message("feat: perks (#2981)\n\nbody (#1)"), "2981")
        self.assertIsNone(relay_sync.pr_from_commit_message("chore: x"))
        self.assertIsNone(relay_sync.pr_from_commit_message(""))

    def test_push_sends_the_bytes_and_checks_the_sha(self) -> None:
        raw = b'{"v":1}\n'
        calls = []

        def fake(method, url, data=None, headers=None):
            calls.append((method, url, data, headers))
            return 200, json.dumps({"sha": hashlib.sha256(data).hexdigest()}).encode()

        relay_sync.push(raw, "tok", "2981", request=fake)
        method, url, data, headers = calls[0]
        self.assertEqual((method, data, headers["Authorization"]), ("PUT", raw, "Bearer tok"))
        self.assertTrue(url.endswith("/perks/source?pr=2981"))
        with self.assertRaises(SystemExit):
            relay_sync.push(raw, "", None, request=fake)
        with self.assertRaises(SystemExit):
            relay_sync.push(raw, "tok", None, request=lambda *a, **k: (200, b'{"sha":"other"}'))

    def test_check_compares_health_with_the_file(self) -> None:
        raw = b"tree"
        health = lambda sha: (lambda *a, **k: (200, json.dumps({"perks": {"perks": {"sourceSha": sha}}}).encode()))
        self.assertTrue(relay_sync.check(raw, request=health(hashlib.sha256(raw).hexdigest()))[0])
        self.assertFalse(relay_sync.check(raw, request=health("stale"))[0])
        self.assertIn("no source", relay_sync.check(raw, request=health(None))[1])

    def test_a_push_waits_out_the_health_cache(self) -> None:
        raw = b"tree"
        answers = iter(["old", "old", hashlib.sha256(raw).hexdigest()])
        fake = lambda *a, **k: (200, json.dumps({"perks": {"perks": {"sourceSha": next(answers)}}}).encode())
        slept = []
        self.assertTrue(relay_sync.settled_check(raw, request=fake, sleep=slept.append)[0])
        self.assertEqual(len(slept), 2)
        stale = lambda *a, **k: (200, json.dumps({"perks": {"perks": {"sourceSha": "old"}}}).encode())
        self.assertFalse(relay_sync.settled_check(raw, request=stale, sleep=lambda s: None, settle_s=10)[0])

    def test_progression_pushes_to_its_own_route_and_health_field(self) -> None:
        raw = b'{"perks":[]}\n'
        calls = []

        def fake(method, url, data=None, headers=None):
            calls.append(url)
            return 200, json.dumps({"sha": hashlib.sha256(data).hexdigest()}).encode()

        relay_sync.push(raw, "tok", "2981", request=fake, kind="progression")
        self.assertTrue(calls[0].endswith("/perks/source/progression"), calls[0])
        health = lambda sha: (lambda *a, **k: (200, json.dumps({"perks": {"perks": {"sourceSha": "x", "progressionSha": sha}}}).encode()))
        self.assertTrue(relay_sync.check(raw, request=health(hashlib.sha256(raw).hexdigest()), kind="progression")[0])
        ok, message = relay_sync.check(raw, request=health("stale"), kind="progression")
        self.assertFalse(ok)
        self.assertIn("progression.json", message)

    def test_the_real_progression_file_is_there(self) -> None:
        doc = json.loads(relay_sync.PROGRESSION.read_text(encoding="utf-8"))
        self.assertTrue(doc["perks"] and doc["costs"]["perkPointsPerRank"])

    def test_draft_ids_and_pr_urls_are_checked_before_any_request(self) -> None:
        with self.assertRaises(SystemExit):
            site_draft.fetch("../../etc", request=lambda *a, **k: (200, b"{}"))
        with self.assertRaises(SystemExit):
            site_draft.report("a" * 24, "https://evil.example/pull/1", request=lambda *a, **k: (200, b"{}"))


if __name__ == "__main__":
    unittest.main()

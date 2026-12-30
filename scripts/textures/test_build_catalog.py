#!/usr/bin/env python3
"""Tests for build-catalog.py. Stdlib only; run with: python3 scripts/textures/test_build_catalog.py"""
import hashlib
import importlib.util
import io
import json
import struct
import tempfile
import unittest
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
_spec = importlib.util.spec_from_file_location("build_catalog", HERE / "build-catalog.py")
bc = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(bc)


def png(w: int, h: int) -> bytes:
    return b"\x89PNG\r\n\x1a\n" + b"\x00\x00\x00\rIHDR" + struct.pack(">II", w, h) + b"\x08\x06\x00\x00\x00"


def jar(files: dict[str, bytes], mod_id: str | None = None, version: str = "1.0") -> bytes:
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w") as z:
        if mod_id:
            toml = f'[[mods]]\nmodId="{mod_id}"\nversion="{version}"\ndisplayName="{mod_id.title()}"\n'
            z.writestr("META-INF/neoforge.mods.toml", toml)
        for name, data in files.items():
            z.writestr(name, data)
    return buf.getvalue()


def open_jar(data: bytes) -> zipfile.ZipFile:
    return zipfile.ZipFile(io.BytesIO(data))


class FakeMods:
    """Stands in for check-mod-ids.py: serves pinned jars from memory, no network."""

    def __init__(self, jars: dict[str, bytes]):
        self.jars = jars

    def cached_jar(self, pin: dict, cache: Path) -> bytes:
        return self.jars[pin["slug"]]


class PngSize(unittest.TestCase):
    def test_reads_width_and_height(self):
        self.assertEqual(bc.png_size(png(16, 96)), (16, 96))

    def test_not_a_png(self):
        self.assertIsNone(bc.png_size(b"GIF89a" + b"\x00" * 30))
        self.assertIsNone(bc.png_size(b"\x89PNG"))


class TexturesIn(unittest.TestCase):
    def test_lists_textures_with_animation_and_editor_flags(self):
        z = open_jar(jar({
            "assets/dungeontrain/textures/block/stage_block.png": png(16, 16),
            "assets/dungeontrain/textures/block/drifting.png": png(16, 64),
            "assets/dungeontrain/textures/block/drifting.png.mcmeta": b"{}",
            "assets/dungeontrain/textures/block/broken.png": b"not a png at all, padded out to 24+",
            "assets/dungeontrain/models/block/x.png": png(1, 1),  # not under textures/
            "pack.png": png(64, 64),
        }))
        editor = bc.editor_regex(["dungeontrain/textures/block/stage_"])
        self.assertEqual(bc.textures_in(z, editor), [
            ["dungeontrain/textures/block/drifting.png", 16, 64, 1, 0],
            ["dungeontrain/textures/block/stage_block.png", 16, 16, 0, 1],
        ])

    def test_editor_patterns_match_from_the_start(self):
        editor = bc.editor_regex(["dungeontrain/textures/block/stage_"])
        z = open_jar(jar({"assets/other/textures/dungeontrain/textures/block/stage_x.png": png(16, 16)}))
        self.assertEqual(bc.textures_in(z, editor)[0][4], 0)


class EditorPatterns(unittest.TestCase):
    def test_reports_patterns_matching_nothing(self):
        keys = ["dungeontrain/textures/block/stage_a.png"]
        self.assertEqual(bc.check_editor_patterns(["dungeontrain/textures/block/stage_", "x/gone/"], keys), ["x/gone/"])

    def test_shipped_patterns_are_valid_regexes(self):
        patterns = json.loads(bc.EDITOR_PATTERNS.read_text())["patterns"]
        self.assertTrue(patterns)
        bc.editor_regex(patterns)


class JarInfo(unittest.TestCase):
    def test_reads_mods_toml(self):
        self.assertEqual(bc.jar_info(open_jar(jar({}, "jade", "15.0"))), ("jade", "Jade", "15.0"))

    def test_placeholder_version_is_unknown(self):
        self.assertEqual(bc.jar_info(open_jar(jar({}, "jade", "${file.jarVersion}")))[2], None)

    def test_no_toml(self):
        self.assertEqual(bc.jar_info(open_jar(jar({}))), (None, None, None))


class PinnedEntries(unittest.TestCase):
    def config(self, *mods: dict) -> dict:
        return {"sable": {"mod_ids": ["sable"]}, "optional_mods": list(mods)}

    def run_pins(self, jars: dict[str, bytes], *mods: dict, nested: frozenset = frozenset()):
        jars = {"sable": jar({}, "sable"), **jars}
        return [e for e, _ in bc.pinned_entries(self.config(*mods), Path("."), set(nested), FakeMods(jars))]

    def test_sibling_inside_the_dt_jar_is_not_listed_twice(self):
        tex = {"assets/kt/textures/a.png": png(16, 16)}
        out = self.run_pins({"keep-trim": jar(tex, "keeptrim")},
                            {"slug": "keep-trim", "mod_ids": ["keeptrim"]}, nested=frozenset({"keeptrim"}))
        self.assertEqual(out, [])

    def test_a_mod_that_bundles_a_nested_sibling_is_still_listed(self):
        out = self.run_pins({"dungeon-perks": jar({"assets/m/textures/a.png": png(16, 16)}, "dungeonperks")},
                            {"slug": "dungeon-perks", "mod_ids": ["dungeonperks", "ediblebackpacks"], "ours": True},
                            nested=frozenset({"ediblebackpacks"}))
        self.assertEqual([(e["id"], e["source"]) for e in out], [("dungeonperks", "ours")])

    def test_one_mod_pinned_per_platform_is_listed_once(self):
        tex = {"assets/windy/textures/a.png": png(16, 16)}
        out = self.run_pins({"windy": jar(tex, "windy"), "windy-configurable": jar(tex, "windy")},
                            {"slug": "windy", "mod_ids": ["windy"]},
                            {"slug": "windy-configurable", "mod_ids": ["windy"], "curseforge_only": True})
        self.assertEqual([e["id"] for e in out], ["windy"])

    def test_bundled_library_ids_do_not_hide_a_mod(self):
        tex = {"assets/vista/textures/a.png": png(16, 16)}
        out = self.run_pins({"vista": jar(tex, "vista")},
                            {"slug": "vista", "mod_ids": ["vista", "sablecompanion"]})
        self.assertEqual([e["id"] for e in out], ["vista"])

    def test_siblings_are_ours_others_are_not(self):
        tex = {"assets/m/textures/a.png": png(16, 16)}
        out = self.run_pins({"pmob": jar(tex, "playermob"), "boP": jar(tex, "biomesoplenty")},
                            {"slug": "pmob", "mod_ids": ["playermob"], "modrinth_pin": False},
                            {"slug": "boP", "mod_ids": ["biomesoplenty"]})
        self.assertEqual([(e["id"], e["source"]) for e in out], [("playermob", "ours"), ("biomesoplenty", "mod")])

    def test_a_pinned_sibling_marked_ours_is_ours(self):
        out = self.run_pins({"dungeon-perks": jar({"assets/m/textures/a.png": png(16, 16)}, "dungeonperks")},
                            {"slug": "dungeon-perks", "mod_ids": ["dungeonperks"], "ours": True})
        self.assertEqual([(e["id"], e["source"]) for e in out], [("dungeonperks", "ours")])

    def test_wrong_sha1_stops_the_build(self):
        data = jar({"assets/m/textures/a.png": png(16, 16)}, "m")
        with self.assertRaises(SystemExit):
            self.run_pins({"m": data}, {"slug": "m", "mod_ids": ["m"], "sha1": "0" * 40})
        ok = self.run_pins({"m": data}, {"slug": "m", "mod_ids": ["m"], "sha1": hashlib.sha1(data).hexdigest()})
        self.assertEqual(len(ok), 1)


class WriteOutput(unittest.TestCase):
    def test_writes_only_our_pictures_and_is_deterministic(self):
        ours = open_jar(jar({"assets/dungeontrain/textures/a.png": png(16, 16)}, "dungeontrain"))
        theirs = open_jar(jar({"assets/minecraft/textures/b.png": png(16, 16)}, "minecraft"))
        pairs = lambda: [bc.mod_entry(ours, "dungeontrain", "ours"), bc.mod_entry(theirs, "minecraft", "vanilla")]
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp)
            (out / "ours" / "stale.png").parent.mkdir(parents=True)
            (out / "ours" / "stale.png").write_bytes(b"x")
            catalog, written = bc.write_output(out, pairs())
            first = (out / "catalog.json").read_bytes()
            self.assertEqual(written, 1)
            self.assertTrue((out / "ours/dungeontrain/textures/a.png").exists())
            self.assertFalse((out / "ours/minecraft").exists())
            self.assertFalse((out / "ours/stale.png").exists())
            self.assertEqual([m["preview"] for m in catalog["mods"]], [True, False])
            bc.write_output(out, pairs())
            self.assertEqual((out / "catalog.json").read_bytes(), first)

    def test_not_our_artwork_is_listed_but_not_written(self):
        ours = open_jar(jar({"assets/dungeontrain/textures/font/emoji/sheet_0.png": png(16, 16),
                             "assets/dungeontrain/textures/a.png": png(16, 16)}, "dungeontrain"))
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp)
            catalog, written = bc.write_output(out, [bc.mod_entry(ours, "dungeontrain", "ours")],
                                               bc.editor_regex(["dungeontrain/textures/font/emoji/"]))
            self.assertEqual(written, 1)
            self.assertFalse((out / "ours/dungeontrain/textures/font").exists())
            self.assertEqual(catalog["mods"][0]["unhosted"], ["dungeontrain/textures/font/emoji/sheet_0.png"])
            self.assertEqual(len(catalog["mods"][0]["textures"]), 2)

    def test_animated_pictures_ship_with_their_mcmeta(self):
        meta = b'{"animation":{"frametime":2}}'
        ours = open_jar(jar({"assets/dungeontrain/textures/block/glow.png": png(16, 64),
                             "assets/dungeontrain/textures/block/glow.png.mcmeta": meta}, "dungeontrain"))
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp)
            bc.write_output(out, [bc.mod_entry(ours, "dungeontrain", "ours")])
            self.assertEqual((out / "ours/dungeontrain/textures/block/glow.png.mcmeta").read_bytes(), meta)


class AddUsage(unittest.TestCase):
    def test_sixth_field_and_editor_textures_never_used(self):
        files = {
            "assets/dungeontrain/textures/block/stage_planks.png": png(16, 16),
            "assets/dungeontrain/textures/block/engine.png": png(16, 16),
            "assets/dungeontrain/blockstates/stage_planks.json": b'{"variants":{"":{"model":"dungeontrain:block/stage_planks"}}}',
            "assets/dungeontrain/models/block/stage_planks.json": b'{"textures":{"all":"dungeontrain:block/stage_planks"}}',
            "assets/dungeontrain/blockstates/engine.json": b'{"variants":{"":{"model":"dungeontrain:block/engine"}}}',
            "assets/dungeontrain/models/block/engine.json": b'{"textures":{"all":"dungeontrain:block/engine"}}',
            "data/dungeontrain/stages.json": b'{"x":{"solid":["dungeontrain:stage_planks"]}}',
        }
        z = open_jar(jar(files, "dungeontrain"))
        pair = bc.mod_entry(z, "dungeontrain", "ours", bc.editor_regex(["dungeontrain/textures/block/stage_"]))
        bands = {"train": {"templates": "^$", "sidecars": "^$", "palettes": ["data/dungeontrain/stages.json"],
                           "blocks": ["dungeontrain:engine"]}, "biomes": [], "structures": []}
        bc.add_usage([pair], bands)
        rows = {r[0]: r for r in pair[0]["textures"]}
        self.assertEqual(rows["dungeontrain/textures/block/engine.png"][5], 1)
        self.assertEqual(rows["dungeontrain/textures/block/stage_planks.png"][5], 0)
        self.assertTrue(all(len(r) == 6 for r in rows.values()))


if __name__ == "__main__":
    unittest.main()

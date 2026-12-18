#!/usr/bin/env python3
"""Tests for usage.py and nbt.py. Stdlib only; run with: python3 scripts/textures/test_usage.py"""
import gzip
import io
import json
import struct
import sys
import unittest
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import nbt  # noqa: E402
import usage  # noqa: E402

# ---- a tiny NBT writer, only for building test templates ------------------------------------------


def _name(text):
    data = text.encode("utf-8")
    return struct.pack(">H", len(data)) + data


def _tagged(value):
    if isinstance(value, dict):
        body = b"".join(bytes([t]) + _name(k) + p for k, (t, p) in ((k, _tagged(v)) for k, v in value.items()))
        return nbt.COMPOUND, body + b"\x00"
    if isinstance(value, str):
        return nbt.STRING, _name(value)
    if isinstance(value, int):
        return nbt.INT, struct.pack(">i", value)
    if isinstance(value, list):
        parts = [_tagged(v) for v in value]
        kind = parts[0][0] if parts else nbt.END
        return nbt.LIST, bytes([kind]) + struct.pack(">i", len(parts)) + b"".join(p for _, p in parts)
    raise TypeError(value)


def template(palette, entities=()):
    root = {"palette": [{"Name": n} for n in palette], "entities": [{"nbt": e} for e in entities], "size": [1, 1, 1]}
    _, payload = _tagged(root)
    return gzip.compress(bytes([nbt.COMPOUND]) + _name("") + payload)


def jar(files):
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w") as z:
        for name, data in files.items():
            z.writestr(name, data if isinstance(data, bytes) else json.dumps(data))
    return zipfile.ZipFile(io.BytesIO(buf.getvalue()))


BANDS = {
    "train": {
        "templates": r"^data/dungeontrain/contents/.+\.nbt$",
        "sidecars": r"^data/dungeontrain/contents/.+\.variants\.json$",
        "palettes": ["data/dungeontrain/stages.json"],
        "blocks": ["dungeontrain:engine"],
    },
    "biomes": ["minecraft"],
    "structures": ["minecraft"],
}


def block(ns, name, model=None):
    """A blockstate + cube_all model for ns:name drawing ns:block/<name>."""
    model = model or f"{ns}:block/{name}"
    path = model.split(":")[1]
    return {
        f"assets/{ns}/blockstates/{name}.json": {"variants": {"": {"model": model}}},
        f"assets/{ns}/models/{path}.json": {"parent": "minecraft:block/cube_all", "textures": {"all": model}},
    }


def keys(*names):
    return {f"{n.split(':')[0]}/textures/{n.split(':')[1]}.png" for n in names}


class Nbt(unittest.TestCase):
    def test_reads_a_template(self):
        data = template(["minecraft:stone", "minecraft:oak_planks"], [{"id": "minecraft:zombie"}])
        blocks, entities = usage.template_contents(data)
        self.assertEqual(blocks, {"minecraft:stone", "minecraft:oak_planks"})
        self.assertEqual([e for e, _ in entities], ["minecraft:zombie"])

    def test_not_nbt(self):
        with self.assertRaises(nbt.NbtError):
            nbt.read(b"\x08\x00\x00")


class Pictures(unittest.TestCase):
    def setUp(self):
        files = {
            "assets/minecraft/models/block/cube_all.json": {"textures": {"particle": "#all"}},
            "assets/minecraft/blockstates/fence.json": {"multipart": [
                {"apply": {"model": "minecraft:block/fence_post"}},
                {"when": {"north": "true"}, "apply": [{"model": "minecraft:block/fence_side"}]}]},
            "assets/minecraft/models/block/fence_post.json": {"textures": {"texture": "minecraft:block/oak_planks"}},
            "assets/minecraft/models/block/fence_side.json": {"parent": "minecraft:block/fence_post"},
            "assets/minecraft/blockstates/oak_sign.json": {"variants": {"": {"model": "minecraft:block/oak_sign"}}},
            "assets/minecraft/models/block/oak_sign.json": {"textures": {"particle": "minecraft:block/oak_planks"}},
            **block("minecraft", "stone"),
        }
        known = keys("minecraft:block/stone", "minecraft:block/oak_planks", "minecraft:entity/signs/oak",
                     "minecraft:entity/zombie/zombie", "minecraft:entity/zombie/husk",
                     "luminous_monsters:entities/cherryzombie", "luminous_monsters:entities/hollow",
                     "minecraft:block/water_still", "minecraft:block/water_flow", "minecraft:block/water_overlay")
        self.p = usage.Pictures(usage.Files([jar(files)]), known)

    def test_parent_chain_and_references(self):
        self.assertEqual(self.p.block("minecraft:stone"), keys("minecraft:block/stone"))
        self.assertEqual(self.p.block("stone[foo=bar]"), keys("minecraft:block/stone"))

    def test_multipart_blockstate(self):
        self.assertEqual(self.p.block("minecraft:fence"), keys("minecraft:block/oak_planks"))

    def test_renderer_drawn_blocks_and_fluids(self):
        self.assertIn("minecraft/textures/entity/signs/oak.png", self.p.block("minecraft:oak_sign"))
        self.assertEqual(len(self.p.block("minecraft:water")), 3)
        self.assertTrue(self.p.is_block("minecraft:water"))
        self.assertFalse(self.p.is_block("minecraft:not_a_block"))

    def test_mobs_by_name(self):
        self.assertEqual(self.p.entity("minecraft:zombie"), keys("minecraft:entity/zombie/zombie", "minecraft:entity/zombie/husk"))
        self.assertEqual(self.p.entity("luminous_monsters:cherry_zombie"), keys("luminous_monsters:entities/cherryzombie"))
        self.assertEqual(self.p.entity("luminous_monsters:hollow_skeleton"), keys("luminous_monsters:entities/hollow"))
        self.assertEqual(self.p.entity("minecraft:cow"), set())


class UsageMasks(unittest.TestCase):
    def test_train_and_biomes(self):
        files = {
            "assets/minecraft/models/block/cube_all.json": {"textures": {"particle": "#all"}},
            **block("minecraft", "oak_planks"), **block("minecraft", "stone"), **block("minecraft", "moss"),
            **block("minecraft", "gold_block"), **block("minecraft", "diamond_block"),
            **block("dungeontrain", "engine"), **block("minecraft", "unused"),
            "data/dungeontrain/contents/room.nbt": template(["minecraft:oak_planks"], [{"id": "minecraft:zombie"}]),
            "data/dungeontrain/contents/room.variants.json": {"variants": {"0,0,0": {"states": ["minecraft:gold_block"]}}},
            "data/dungeontrain/stages.json": {"stone": {"palette": {"solid": ["minecraft:stone"]}}},
            "data/minecraft/worldgen/configured_feature/moss.json": {"type": "minecraft:simple_block", "config": {
                "to_place": {"type": "minecraft:simple_state_provider", "state": {"Name": "minecraft:moss"}}}},
            "data/minecraft/worldgen/biome/plains.json": {"features": [["minecraft:moss_patch"]], "spawners": {
                "monster": [{"type": "minecraft:creeper", "weight": 100, "minCount": 1, "maxCount": 4}]}},
            "data/minecraft/structure/house.nbt": template(["minecraft:stone", "minecraft:diamond_block"]),
        }
        known = keys("minecraft:block/oak_planks", "minecraft:block/stone", "minecraft:block/moss",
                     "minecraft:block/gold_block", "minecraft:block/diamond_block", "dungeontrain:block/engine",
                     "minecraft:block/unused", "minecraft:entity/zombie/zombie", "minecraft:entity/creeper/creeper")
        masks = usage.usage_masks([jar(files)], known, BANDS)
        T, B = usage.TRAIN, usage.BIOMES
        self.assertEqual(masks.get("minecraft/textures/block/oak_planks.png"), T)  # template palette
        self.assertEqual(masks.get("minecraft/textures/block/gold_block.png"), T)  # variants sidecar
        self.assertEqual(masks.get("dungeontrain/textures/block/engine.png"), T)  # placed from code
        self.assertEqual(masks.get("minecraft/textures/entity/zombie/zombie.png"), T)  # mob in a template
        self.assertEqual(masks.get("minecraft/textures/block/stone.png"), T | B)  # stage palette + structure
        self.assertEqual(masks.get("minecraft/textures/block/moss.png"), B)  # configured feature
        self.assertEqual(masks.get("minecraft/textures/block/diamond_block.png"), B)  # structure template
        self.assertEqual(masks.get("minecraft/textures/entity/creeper/creeper.png"), B)  # biome spawner
        self.assertNotIn("minecraft/textures/block/unused.png", masks)

    def test_shipped_bands_file(self):
        bands = json.loads((HERE / "train-bands.json").read_text())
        for pattern in (bands["train"]["templates"], bands["train"]["sidecars"]):
            usage.re.compile(pattern)
        self.assertIn("minecraft", bands["biomes"])
        self.assertTrue(all(isinstance(b, str) and ":" in b for b in bands["train"]["blocks"]))
        train = usage.re.compile(bands["train"]["templates"])
        self.assertTrue(train.match("data/dungeontrain/portals/room/abandonedroom.nbt"), "dimensional rooms ride the train")
        self.assertFalse(train.match("data/dungeontrain/chunk_frames/stone_frame.nbt"), "chunk dimensions are not the train")
        self.assertFalse(train.match("data/dungeontrain/structure/lost_city/office.nbt"))


if __name__ == "__main__":
    unittest.main()

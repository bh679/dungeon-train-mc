"""Where each modpack texture is used: on the train, in the biomes the train passes, or neither.

build-catalog.py calls usage_masks() with every jar it lists. The answer is a bit mask per texture key
(TRAIN = 1, BIOMES = 2), worked out from the game's own data, the same way the game finds a block's
pictures:

  block id -> assets/<ns>/blockstates/<id>.json -> its models -> each model's parents -> "textures"

What counts as used is set in train-bands.json:
  * train: every block in DT's bundled templates (their .nbt palettes), the blocks their *.variants.json
    sidecars can roll in, the stage palettes (stages.json, track_stages.json), and the mobs, frames and
    paintings saved in the templates.
  * biomes: every block named anywhere in the band mods' worldgen data (biomes, features, surface rules,
    structures, pools), their structure templates, and every mob a biome or biome modifier spawns.

Blocks a mod places from code, and mob pictures named unlike the mob, are not found. A mob's pictures are
matched by name, because the game picks them in code: minecraft:zombie counts textures/entity/zombie/...
"""
import bisect
import json
import re
from pathlib import PurePosixPath

import nbt  # scripts/textures/nbt.py; build-catalog.py puts this folder on sys.path

TRAIN, BIOMES = 1, 2
ID = re.compile(r"^(?:([a-z0-9_.-]+):)?([a-z0-9_./-]+)$")
# Blocks drawn by a block entity renderer, not a model: their pictures live under textures/entity/.
# (block path pattern, texture folder or file prefixes under <ns>/textures/entity/; {1} is the match).
ENTITY_BLOCKS = [
    (re.compile(r"^(.+?)_(?:wall_)?hanging_sign$"), ["signs/hanging/{1}"]),
    (re.compile(r"^(.+?)_(?:wall_)?sign$"), ["signs/{1}"]),
    (re.compile(r"^(.+)_bed$"), ["bed/{1}"]),
    (re.compile(r"^(.+)_shulker_box$"), ["shulker/shulker_{1}"]),
    (re.compile(r"^shulker_box$"), ["shulker/shulker."]),
    (re.compile(r"^ender_chest$"), ["chest/ender"]),
    (re.compile(r"^trapped_chest$"), ["chest/trapped"]),
    (re.compile(r"^chest$"), ["chest/normal"]),
    (re.compile(r"^(.+)_chest$"), ["chest/{1}"]),
    (re.compile(r"^.*_(?:wall_)?banner$"), ["banner_base", "banner/base"]),
    (re.compile(r"^bell$"), ["bell/"]),
    (re.compile(r"^(?:lectern|enchanting_table)$"), ["enchanting_table_book"]),
    (re.compile(r"^conduit$"), ["conduit/"]),
    (re.compile(r"^decorated_pot$"), ["decorated_pot/"]),
]
FLUIDS = {
    "minecraft:water": ["block/water_still", "block/water_flow", "block/water_overlay"],
    "minecraft:lava": ["block/lava_still", "block/lava_flow"],
}
# Blocks that draw pictures their models don't name: Fast Paintings' painting block shows the vanilla
# painting variants.
BLOCK_PICTURES = {
    "fastpaintings:painting": ["minecraft/textures/painting/"],
}
# Entities whose pictures sit somewhere their id doesn't say.
ENTITY_PICTURES = {
    "minecraft:armor_stand": ["minecraft/textures/entity/armorstand/"],
    "minecraft:item_frame": ["minecraft/textures/block/item_frame"],
    "minecraft:glow_item_frame": ["minecraft/textures/block/glow_item_frame"],
    "minecraft:painting": ["minecraft/textures/painting/back"],
}


def parse_id(text, default_ns="minecraft"):
    """("ns", "path") for a resource id string, or None when it isn't one."""
    if not isinstance(text, str):
        return None
    m = ID.match(text.split("[", 1)[0].strip())
    if not m or not m.group(2):
        return None
    return m.group(1) or default_ns, m.group(2)


class Files:
    """Every file of every jar, first jar wins (DT first, so its overrides of other mods' data count)."""

    def __init__(self, zips):
        self.where = {}
        for z in zips:
            for name in z.namelist():
                if not name.endswith("/"):
                    self.where.setdefault(name, z)

    def has(self, path):
        return path in self.where

    def read(self, path):
        return self.where[path].read(path)

    def json(self, path):
        try:
            return json.loads(self.read(path).decode("utf-8-sig"))
        except (KeyError, ValueError, UnicodeDecodeError):
            return None

    def matching(self, pattern):
        return sorted(p for p in self.where if pattern.match(p))


class Pictures:
    """Block, model and mob ids to texture keys ("ns/textures/....png"), cached."""

    def __init__(self, files, known_keys):
        self.files = files
        self.known = sorted(known_keys)
        self.known_set = set(known_keys)
        self._models = {}
        self._blocks = {}

    def model(self, model_id):
        """Every texture a model draws: its own "textures" and its parents', with #references followed."""
        if model_id in self._models:
            return self._models[model_id]
        self._models[model_id] = set()  # a parent loop ends here
        textures = {}
        current, seen = model_id, set()
        while current and current not in seen:
            seen.add(current)
            ns, path = parse_id(current) or (None, None)
            data = self.files.json(f"assets/{ns}/models/{path}.json") if ns else None
            if not data:
                break
            for name, value in (data.get("textures") or {}).items():
                textures.setdefault(name, value)
            current = data.get("parent")
        out = set()
        for value in textures.values():
            for _ in range(8):  # "#all" -> "#side" -> "ns:block/x"
                if isinstance(value, str) and value.startswith("#"):
                    value = textures.get(value[1:])
                else:
                    break
            if isinstance(value, dict):
                value = value.get("sprite")
            ref = parse_id(value) if isinstance(value, str) and not value.startswith("#") else None
            if ref:
                key = f"{ref[0]}/textures/{ref[1]}.png"
                if key in self.known_set:
                    out.add(key)
        self._models[model_id] = out
        return out

    def block(self, block_id):
        """Every texture a block shows, from its blockstate's models, plus renderer-drawn pictures."""
        ref = parse_id(block_id)
        if not ref:
            return set()
        full = f"{ref[0]}:{ref[1]}"
        if full in self._blocks:
            return self._blocks[full]
        out = set()
        state = self.files.json(f"assets/{ref[0]}/blockstates/{ref[1]}.json")
        if state:
            for model in models_in_blockstate(state):
                out |= self.model(model)
        for prefix in BLOCK_PICTURES.get(full, []):
            out |= self.prefixed(prefix)
        for path in FLUIDS.get(full, []):
            out.add(f"minecraft/textures/{path}.png")
        for pattern, prefixes in ENTITY_BLOCKS:
            m = pattern.match(ref[1])
            if m:
                for prefix in prefixes:
                    out |= self.prefixed(f"{ref[0]}/textures/entity/" + prefix.replace("{1}", m.group(1) if m.groups() else ""))
                break
        self._blocks[full] = out
        return out

    def is_block(self, block_id):
        ref = parse_id(block_id)
        return bool(ref) and (self.files.has(f"assets/{ref[0]}/blockstates/{ref[1]}.json") or f"{ref[0]}:{ref[1]}" in FLUIDS)

    def entity(self, entity_id, extra=None):
        """A mob's pictures, by name: <ns>/textures/entity/<name>/... or .../entity/<name>*.png.

        Mods spell their folders and files their own way ("entities/", "cherryzombie.png" for
        cherry_zombie, "hollow.png" for hollow_skeleton), so names are compared without underscores,
        and a file named for the start of the mob's name counts too."""
        ref = parse_id(entity_id)
        if not ref:
            return set()
        full = f"{ref[0]}:{ref[1]}"
        out = set()
        for prefix in ENTITY_PICTURES.get(full, []):
            out |= self.prefixed(prefix)
        if extra:
            out |= extra
        if full in ENTITY_PICTURES:
            return out
        name = squash(ref[1].rsplit("/", 1)[-1])
        for folder in ("entity/", "entities/"):
            base = f"{ref[0]}/textures/{folder}"
            for key in self.prefixed(base):
                rest = key[len(base):]
                folders = [squash(p) for p in rest.split("/")[:-1]]
                stem = squash(PurePosixPath(rest).stem)
                if name in folders or names_match(stem, name):
                    out.add(key)
        return out

    def prefixed(self, prefix):
        i = bisect.bisect_left(self.known, prefix)
        out = set()
        while i < len(self.known) and self.known[i].startswith(prefix):
            out.add(self.known[i])
            i += 1
        return out


def squash(text):
    return text.replace("_", "").replace("-", "")


def names_match(stem, name):
    """A picture's file stem and a mob's name, both without underscores: equal, the picture adding a
    suffix ("zombie_eyes"), or the picture naming the start of the mob ("hollow" for hollowskeleton)."""
    if stem == name or stem.startswith(name):
        return True
    return len(stem) >= 4 and name.startswith(stem)


def models_in_blockstate(state):
    """Model ids a blockstate file uses, from its "variants" or "multipart" form."""
    found = []

    def take(value):
        for v in value if isinstance(value, list) else [value]:
            if isinstance(v, dict) and isinstance(v.get("model"), str):
                found.append(v["model"])

    for value in (state.get("variants") or {}).values():
        take(value)
    for part in state.get("multipart") or []:
        if isinstance(part, dict):
            take(part.get("apply"))
    return found


def strings_in(value):
    """Every string anywhere in a JSON value (keys of a "Properties" map aside)."""
    if isinstance(value, str):
        yield value
    elif isinstance(value, dict):
        for k, v in value.items():
            if k != "Properties":
                yield from strings_in(v)
    elif isinstance(value, list):
        for v in value:
            yield from strings_in(v)


def spawned_in(value):
    """Mob ids in spawner entries ({"type": id, "weight": n, "minCount"/"maxCount": n}) anywhere in JSON."""
    if isinstance(value, dict):
        if isinstance(value.get("type"), str) and "weight" in value and ("minCount" in value or "maxCount" in value):
            yield value["type"]
        for v in value.values():
            yield from spawned_in(v)
    elif isinstance(value, list):
        for v in value:
            yield from spawned_in(v)


def template_contents(data):
    """(block ids, [(entity id, entity nbt)]) in a structure template's .nbt bytes."""
    root = nbt.read(data)
    palettes = root.get("palettes") or [root.get("palette") or []]
    blocks = {s.get("Name") for p in palettes for s in p if isinstance(s, dict) and s.get("Name")}
    entities = []
    for e in root.get("entities") or []:
        tag = e.get("nbt") if isinstance(e, dict) else None
        if isinstance(tag, dict) and isinstance(tag.get("id"), str):
            entities.append((tag["id"], tag))
    return blocks, entities


def painting_pictures(pictures, tag):
    """A saved painting's own picture: its "variant" names textures/painting/<variant>.png."""
    ref = parse_id(tag.get("variant") or tag.get("Variant") or "")
    return pictures.prefixed(f"{ref[0]}/textures/painting/{ref[1]}.png") if ref else set()


def train_pictures(files, pictures, bands):
    out = set()
    blocks = set()
    templates = re.compile(bands["train"]["templates"])
    for path in files.matching(templates):
        try:
            found, entities = template_contents(files.read(path))
        except nbt.NbtError as err:
            raise SystemExit(f"{path}: not a readable structure template ({err})")
        blocks |= found
        for entity_id, tag in entities:
            extra = painting_pictures(pictures, tag) if entity_id == "minecraft:painting" else None
            out |= pictures.entity(entity_id, extra)
    sidecars = [files.json(p) for p in files.matching(re.compile(bands["train"]["sidecars"]))]
    palettes = [files.json(p) for p in bands["train"]["palettes"]]
    for data in sidecars + palettes:
        blocks |= {s for s in strings_in(data) if pictures.is_block(s)}
    blocks |= set(bands["train"].get("blocks", []))
    for block in blocks:
        out |= pictures.block(block)
    return out


def biome_pictures(files, pictures, bands):
    out = set()
    namespaces = "|".join(re.escape(ns) for ns in bands["biomes"])
    worldgen = files.matching(re.compile(rf"^data/({namespaces})/worldgen/.+\.json$"))
    modifiers = files.matching(re.compile(r"^data/[^/]+/neoforge/biome_modifier/.+\.json$"))
    for path in worldgen + modifiers:
        data = files.json(path)
        for s in strings_in(data):
            if pictures.is_block(s):
                out |= pictures.block(s)
        for mob in spawned_in(data):
            out |= pictures.entity(mob)
    structures = "|".join(re.escape(ns) for ns in bands["structures"])
    for path in files.matching(re.compile(rf"^data/({structures})/structures?/.+\.nbt$")):
        try:
            blocks, entities = template_contents(files.read(path))
        except nbt.NbtError:
            continue  # a broken template in another mod's jar is not ours to fail on
        for block in blocks:
            out |= pictures.block(block)
        for entity_id, tag in entities:
            extra = painting_pictures(pictures, tag) if entity_id == "minecraft:painting" else None
            out |= pictures.entity(entity_id, extra)
    return out


def usage_masks(zips, known_keys, bands):
    """{texture key: TRAIN | BIOMES bits} for every key that is used; unused keys are left out."""
    files = Files(zips)
    pictures = Pictures(files, known_keys)
    masks = {}
    for key in train_pictures(files, pictures, bands):
        masks[key] = masks.get(key, 0) | TRAIN
    for key in biome_pictures(files, pictures, bands):
        masks[key] = masks.get(key, 0) | BIOMES
    return masks

#!/usr/bin/env python3
"""Build the data behind dungeon.training/textures/: every texture in the modpack, by mod.

Reads the modpack's pinned mods (modpack/modpack.config.json), the vanilla client jar and a built
Dungeon Train jar (its jarJar'd siblings included), and writes:

  <out>/catalog.json   every texture as [path, width, height, animated, editor, used], grouped by mod;
                       used is a bit mask from usage.py: 1 on the train, 2 in the biomes it passes
  <out>/ours/<path>    the pictures of OUR mods only (DT, its jarJar'd siblings, the five sibling
                       mods with "modrinth_pin": false or "ours": true). Mojang's and other authors' pictures are
                       never written: the page lists their paths and sizes and shows the pictures
                       from the player's own files.

<path> is the texture's path after "assets/", e.g. "minecraft/textures/block/stone.png" -- the
same path a texture pack uses, which is what the page checks packs against.

The output carries no date or version, so an unchanged modpack gives byte-identical files and the
relay sync (scripts/relay/sync-textures-catalog.sh) opens no pull request.

Usage:
  python3 scripts/textures/build-catalog.py build/libs/dungeontrain-<v>.jar --out build/textures
"""
import argparse
import hashlib
import importlib.util
import io
import json
import re
import shutil
import struct
import sys
import tomllib
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import usage  # noqa: E402  (needs HERE on sys.path)

REPO_ROOT = HERE.parents[1]
DEFAULT_CONFIG = REPO_ROOT / "modpack" / "modpack.config.json"
EDITOR_PATTERNS = HERE / "editor-textures.json"
NOT_HOSTED_PATTERNS = HERE / "not-hosted.json"
TRAIN_BANDS = HERE / "train-bands.json"
MINECRAFT = "1.21.1"
VERSION_MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
SCHEMA_VERSION = "1.1"  # 1.1: each texture row gained a sixth field, "used"
TEXTURE = re.compile(r"^assets/([^/]+/textures/.+\.png)$")
TOML_NAMES = ("META-INF/neoforge.mods.toml", "META-INF/mods.toml")
# Libraries DT carries in jarJar that are not mods and have no textures worth listing.
SKIP_NESTED = re.compile(r"^META-INF/jarjar/(joml-primitives)-")


def load_mod_ids_module():
    """check-mod-ids.py owns the pinned-jar download + cache; reuse it rather than a second copy."""
    path = REPO_ROOT / "scripts" / "modpack" / "check-mod-ids.py"
    spec = importlib.util.spec_from_file_location("check_mod_ids", path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


# ---- reading jars -------------------------------------------------------------------------------

def png_size(head):
    """(width, height) from a PNG's first 24 bytes, or None when it is not a PNG."""
    if len(head) < 24 or head[:8] != b"\x89PNG\r\n\x1a\n" or head[12:16] != b"IHDR":
        return None
    return struct.unpack(">II", head[16:24])


def jar_info(z):
    """(mod id, display name, version) from a jar's mods.toml; Nones when it has none."""
    for name in TOML_NAMES:
        if name in z.namelist():
            try:
                mods = tomllib.loads(z.read(name).decode("utf-8")).get("mods") or [{}]
            except (tomllib.TOMLDecodeError, UnicodeDecodeError):
                return None, None, None
            first = mods[0]
            version = first.get("version")
            return first.get("modId"), first.get("displayName"), None if version == "${file.jarVersion}" else version
    return None, None, None


def textures_in(z, editor=None):
    """Sorted [path, w, h, animated, editor] for every PNG under assets/*/textures/ in an open zip."""
    names = set(z.namelist())
    out = []
    for name in sorted(names):
        m = TEXTURE.match(name)
        if not m:
            continue
        with z.open(name) as f:
            size = png_size(f.read(24))
        if not size:
            continue
        key = m.group(1)
        flag = 1 if editor and editor.match(key) else 0
        out.append([key, size[0], size[1], 1 if name + ".mcmeta" in names else 0, flag])
    return out


def nested_jars(z):
    """(entry name, bytes) for each jarJar'd mod inside a jar."""
    for name in sorted(z.namelist()):
        if name.startswith("META-INF/jarjar/") and name.endswith(".jar") and not SKIP_NESTED.match(name):
            yield name, z.read(name)


# ---- the catalog ----------------------------------------------------------------------------------

def mod_entry(z, fallback_id, source, editor=None):
    mod_id, name, version = jar_info(z)
    textures = textures_in(z, editor)
    return {
        "id": mod_id or fallback_id,
        "name": name or fallback_id,
        "version": version,
        "source": source,
        "textures": textures,
    }, z


def editor_regex(patterns):
    return re.compile("|".join(f"(?:{p})" for p in patterns)) if patterns else None


def check_editor_patterns(patterns, keys):
    """Patterns that match none of DT's textures: a renamed folder would silently show editor blocks."""
    return [p for p in patterns if not any(re.match(p, k) for k in keys)]


def ours_entries(dt_jar, editor):
    """DT itself plus every mod it jarJars. Returns (entries, open zips to copy pictures from)."""
    outer = zipfile.ZipFile(dt_jar)
    entries = [mod_entry(outer, "dungeontrain", "ours", editor)]
    for name, data in nested_jars(outer):
        inner = zipfile.ZipFile(io.BytesIO(data))
        entry, _ = mod_entry(inner, Path(name).stem, "ours")
        if entry["textures"]:
            entries.append((entry, inner))
    return entries


def pinned_entries(config, cache, nested_ids, mods):
    """Every pinned modpack mod not already inside the DT jar: (entry, zip) pairs."""
    pins = [("Sable", {**config["sable"], "slug": "sable", "name": "Sable"})]
    pins += [(m.get("name") or m["slug"], m) for m in config["optional_mods"]]
    out = []
    seen = set(nested_ids)
    for label, pin in pins:
        ids = set(pin.get("mod_ids") or [])
        if ids and ids <= nested_ids:
            continue  # a hybrid sibling: its copy inside the DT jar was listed already
        # Not "any id": Dungeon Perks bundles Edible Backpacks, which DT nests too, and is still its own mod.
        data = mods.cached_jar(pin, cache)
        if pin.get("sha1") and hashlib.sha1(data).hexdigest() != pin["sha1"]:
            raise SystemExit(f"{label}: downloaded jar does not match its pinned sha1")
        source = "ours" if pin.get("modrinth_pin") is False or pin.get("ours") else "mod"
        entry, z = mod_entry(zipfile.ZipFile(io.BytesIO(data)), pin["slug"], source)
        entry["name"] = pin.get("name") or entry["name"]
        entry["version"] = entry["version"] or pin.get("version")
        # One mod pinned twice, once per platform (Windy on Modrinth, Windy: Configurable on
        # CurseForge), is listed once. Keyed on the jar's own first mod id, not the pin's mod_ids,
        # which also name libraries a jar bundles (Vista's carries sablecompanion).
        if entry["textures"] and entry["id"] not in seen:
            seen.add(entry["id"])
            out.append((entry, z))
    return out


def vanilla_entry(mods, cache):
    path = cache / f"minecraft-{MINECRAFT}-client.jar"
    if not path.exists():
        manifest = json.loads(mods.fetch(VERSION_MANIFEST))
        url = next(v["url"] for v in manifest["versions"] if v["id"] == MINECRAFT)
        client = json.loads(mods.fetch(url))["downloads"]["client"]
        data = mods.fetch(client["url"])
        if hashlib.sha1(data).hexdigest() != client["sha1"]:
            raise SystemExit("Minecraft client jar does not match Mojang's sha1")
        cache.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data)
    entry, z = mod_entry(zipfile.ZipFile(path), "minecraft", "vanilla")
    entry.update(id="minecraft", name="Minecraft", version=MINECRAFT)
    return entry, z


def add_usage(pairs, bands):
    """Appends each texture row's "used" bit mask (usage.TRAIN | usage.BIOMES, 0 when neither).

    An editor-only texture is never "used": the stage blocks in DT's templates are swapped for the
    band's own blocks before a player sees them."""
    keys = {t[0] for entry, _ in pairs for t in entry["textures"]}
    masks = usage.usage_masks([z for _, z in pairs], keys, bands)
    for entry, _ in pairs:
        entry["textures"] = [row[:5] + [0 if row[4] else masks.get(row[0], 0)] for row in entry["textures"]]
    return masks


def write_output(out, pairs, not_hosted=None):
    """catalog.json plus ours/ pictures. Replaces whatever was in out/ours.

    A texture in one of our jars that is not our artwork (Twemoji's emoji, other brands' logos) is
    listed in its mod's "unhosted" list and its picture is not written.

    An animated texture's .mcmeta goes next to its picture, so the page can play it at the game's speed."""
    out.mkdir(parents=True, exist_ok=True)
    ours_dir = out / "ours"
    if ours_dir.exists():
        shutil.rmtree(ours_dir)
    written = set()
    for entry, z in pairs:
        entry["preview"] = entry["source"] == "ours"
        if not entry["preview"]:
            continue
        unhosted = [t[0] for t in entry["textures"] if not_hosted and not_hosted.match(t[0])]
        if unhosted:
            entry["unhosted"] = unhosted
        for key, _w, _h, animated, *_ in entry["textures"]:
            if key in written or key in unhosted:
                continue
            target = ours_dir / key
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(z.read("assets/" + key))
            if animated:
                (ours_dir / (key + ".mcmeta")).write_bytes(z.read("assets/" + key + ".mcmeta"))
            written.add(key)
    catalog = {"schemaVersion": SCHEMA_VERSION, "minecraft": MINECRAFT, "mods": [e for e, _ in pairs]}
    (out / "catalog.json").write_text(json.dumps(catalog, separators=(",", ":"), ensure_ascii=False) + "\n")
    return catalog, len(written)


def build(dt_jar, out, config_path, cache):
    mods = load_mod_ids_module()
    patterns = json.loads(EDITOR_PATTERNS.read_text())["patterns"]
    editor = editor_regex(patterns)
    ours = ours_entries(dt_jar, editor)
    dt_entry, _ = ours[0]
    unmatched = check_editor_patterns(patterns, [t[0] for t in dt_entry["textures"]])
    if unmatched:
        raise SystemExit("editor-textures.json patterns that match no DT texture: " + ", ".join(unmatched))
    nested_ids = {e["id"] for e, _ in ours[1:]}
    config = json.loads(Path(config_path).read_text())
    pairs = ours[:1] + [vanilla_entry(mods, cache)] + ours[1:] + pinned_entries(config, cache, nested_ids, mods)
    not_hosted = editor_regex(json.loads(NOT_HOSTED_PATTERNS.read_text())["patterns"])
    add_usage(pairs, json.loads(TRAIN_BANDS.read_text()))
    return write_output(out, pairs, not_hosted)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("dt_jar", type=Path, help="a built dungeontrain-<v>.jar (not the -curseforge one)")
    parser.add_argument("--out", type=Path, default=REPO_ROOT / "build" / "textures")
    parser.add_argument("--config", type=Path, default=DEFAULT_CONFIG)
    parser.add_argument("--cache", type=Path, default=None, help="jar cache (default: check-mod-ids.py's)")
    args = parser.parse_args(argv)
    cache = args.cache or load_mod_ids_module().DEFAULT_CACHE
    catalog, pictures = build(args.dt_jar, args.out, args.config, cache)
    rows = [t for m in catalog["mods"] for t in m["textures"]]
    train = sum(1 for t in rows if t[5] & usage.TRAIN)
    biomes = sum(1 for t in rows if t[5] & usage.BIOMES)
    print(f"{len(rows)} textures in {len(catalog['mods'])} mods; {pictures} of ours written to {args.out}/ours; "
          f"used: {train} on the train, {biomes} in the biomes it passes")
    return 0


if __name__ == "__main__":
    sys.exit(main())

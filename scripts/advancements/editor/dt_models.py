"""Dungeon Train's own blocks and items, drawn from their models in the working tree.

DT's hand-drawn item sprites are read directly by ``textures.Textures._dt_item``; everything else DT
registers (the Drifting Engine Block, stage blocks, flags, skyboxes…) only has a model, so this follows
the model's parent chain the way the game does: a ``item/generated`` model is its ``layer0`` sprite,
anything else is drawn as the inventory cube from its top, front and side textures. Models the game
draws with code (``builtin/entity``) or tints at runtime (spawn eggs) give ``None`` and stay out of the
editor's icon search rather than showing as something they are not.
"""
from __future__ import annotations

import json
import re
from pathlib import Path
from typing import Callable

from PIL import Image

#: DT's assets in the working tree.
DT_ASSETS = Path(__file__).resolve().parents[3] / "src/main/resources/assets/dungeontrain"

#: Parents that mean "a flat sprite from layer0".
_FLAT_PARENTS = {"item/generated", "item/handheld", "item/handheld_rod", "builtin/generated"}
#: Parents the game draws with code or tints at runtime: no honest icon from textures alone.
_SKIP_PARENTS = {"builtin/entity", "item/template_spawn_egg"}

#: Texture keys to try for each face of the inventory cube, most specific first.
_TOP_KEYS = ("up", "top", "end", "all", "texture", "particle")
_FRONT_KEYS = ("north", "front", "side", "all", "texture", "particle")
_SIDE_KEYS = ("east", "side", "all", "texture", "particle")

#: Reads ``assets/minecraft/<path>`` from the client jar: JSON as a dict, PNG as an image, or None.
McJson = Callable[[str], "dict | None"]
McImg = Callable[[str], "Image.Image | None"]


def item_names() -> list[str]:
    """Every DT item model's name (``models/item/<name>.json``), sorted."""
    folder = DT_ASSETS / "models/item"
    return sorted(p.stem for p in folder.glob("*.json")) if folder.is_dir() else []


def _split(ref: str) -> tuple[str, str]:
    ns, sep, path = ref.partition(":")
    return (ns, path) if sep else ("minecraft", ref)


def _model(ref: str, mc_json: McJson) -> dict | None:
    ns, path = _split(ref)
    if ns == "dungeontrain":
        file = DT_ASSETS / "models" / f"{path}.json"
        return json.loads(file.read_text(encoding="utf-8")) if file.is_file() else None
    if ns == "minecraft":
        return mc_json(f"assets/minecraft/models/{path}.json")
    return None


def _texture(ref: str, mc_img: McImg) -> Image.Image | None:
    ns, path = _split(ref)
    if ns == "dungeontrain":
        file = DT_ASSETS / "textures" / f"{path}.png"
        return Image.open(file).convert("RGBA") if file.is_file() else None
    if ns == "minecraft":
        return mc_img(f"assets/minecraft/textures/{path}.png")
    return None


def _resolve(name: str, mc_json: McJson) -> tuple[str | None, dict[str, str]]:
    """Walk the parent chain from ``dungeontrain:item/<name>``: (the kind it ends in, merged textures).

    The kind is ``"flat"``, ``"skip"`` or ``"cube"``. Child textures win over a parent's, as in game.
    """
    textures: dict[str, str] = {}
    ref, seen = f"dungeontrain:item/{name}", set()
    while ref and ref not in seen:
        seen.add(ref)
        _, path = _split(ref)
        if path in _FLAT_PARENTS:
            return "flat", textures
        if path in _SKIP_PARENTS:
            return "skip", textures
        model = _model(ref, mc_json)
        if model is None:
            return None, textures
        textures = {**model.get("textures", {}), **textures}
        ref = model.get("parent")
    return "cube", textures


def _lookup(textures: dict[str, str], key: str) -> str | None:
    """A texture key's value, following ``#other`` references."""
    value, hops = textures.get(key), 0
    while value is not None and value.startswith("#") and hops < 8:
        value, hops = textures.get(value[1:]), hops + 1
    return value


def _pick(textures: dict[str, str], keys: tuple[str, ...], mc_img: McImg) -> Image.Image | None:
    for key in keys:
        ref = _lookup(textures, key)
        if ref and not ref.startswith("#"):
            img = _texture(ref, mc_img)
            if img is not None:
                return img
    return None


def render(name: str, mc_json: McJson, mc_img: McImg,
           flat: Callable[[Image.Image], Image.Image],
           cube: Callable[[Image.Image, Image.Image, Image.Image], Image.Image]) -> Image.Image | None:
    """The 32×32 inventory icon of ``dungeontrain:<name>`` drawn from its model, or None."""
    if not re.fullmatch(r"[a-z0-9_]+", name):
        return None
    kind, textures = _resolve(name, mc_json)
    if kind == "flat":
        img = _texture(_lookup(textures, "layer0") or "", mc_img)
        return flat(img) if img is not None else None
    if kind != "cube":
        return None
    top = _pick(textures, _TOP_KEYS, mc_img)
    front = _pick(textures, _FRONT_KEYS, mc_img)
    side = _pick(textures, _SIDE_KEYS, mc_img)
    return cube(top, front, side) if top and front and side else None

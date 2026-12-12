#!/usr/bin/env python3
"""Builds the Dungeon Chest's empty-slot outlines for its key and emerald slots, in vanilla's style.

Vanilla's empty-slot icons (empty_slot_sword, empty_armor_slot_helmet, ...) are a one-pixel outline of
the item in flat grey (85, 85, 85), with a detail or two inside (the helmet's eye slit). These trace each
item's own silhouette the same way and keep one telling detail inside: the trial key's eyes, the Dungeon
Trial Key's window, the Tribute Key's band, so the four key slots read apart.

    python3 -I scripts/dungeon-chest/build-slot-icons.py <client-extra.jar> <out dir>

<out dir> is src/main/resources/assets/dungeontrain/textures/item.
"""
import io
import sys
import zipfile
from pathlib import Path

from PIL import Image

GREY = (85, 85, 85, 255)
ITEM_TEXTURES = Path(__file__).resolve().parents[2] / "src/main/resources/assets/dungeontrain/textures/item"

# name -> (source, details inside the outline as (x, y) pixels)
ICONS = {
    "empty_slot_trial_key": ("minecraft:trial_key", [(6, 3), (9, 3)]),
    "empty_slot_ominous_trial_key": ("minecraft:ominous_trial_key", [(6, 4), (9, 4)]),
    "empty_slot_dungeon_trial_key": ("dungeontrain:dungeon_trial_key", [(x, y) for x in range(6, 10) for y in (2, 3)]),
    "empty_slot_tribute_key": ("dungeontrain:tribute_key", [(x, 3) for x in range(7, 10)]),
    "empty_slot_emerald": ("minecraft:emerald", []),
}


def source(jar, ref):
    namespace, name = ref.split(":")
    if namespace == "dungeontrain":
        return Image.open(ITEM_TEXTURES / f"{name}.png").convert("RGBA")
    with jar.open(f"assets/minecraft/textures/item/{name}.png") as f:
        return Image.open(io.BytesIO(f.read())).convert("RGBA")


def outline(item, details):
    w, h = item.size
    solid = lambda x, y: 0 <= x < w and 0 <= y < h and item.getpixel((x, y))[3] > 0
    out = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    for y in range(h):
        for x in range(w):
            edge = any(not solid(x + dx, y + dy) for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)))
            if solid(x, y) and edge:
                out.putpixel((x, y), GREY)
    for x, y in details:
        out.putpixel((x, y), GREY)
    return out


def main(jar_path, out_dir):
    out_dir = Path(out_dir)
    with zipfile.ZipFile(jar_path) as jar:
        for name, (ref, details) in ICONS.items():
            path = out_dir / f"{name}.png"
            outline(source(jar, ref), details).save(path)
            print("wrote", path)


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])

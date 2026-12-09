#!/usr/bin/env python3
"""Builds the Dungeon Chest's 64x64 chest texture from vanilla 1.21.1 block textures.

Dark oak planks with gold corner caps and an iron lock, in vanilla chest style: each face has a 1px
outline in the darkened plank colour, the block texture fills the inside, and 2x2 caps sit on the
corners. Faces go where vanilla's chest model reads them (entity/chest/normal.png's layout). The model
is drawn upside down, so every face is flipped vertically on the sheet.

    python3 -I scripts/dungeon-chest/build-texture.py <client-extra.jar> <out.png>

The jar is Minecraft's client resources, e.g. ~/.gradle/caches/fabric-loom/1.21.1/neoforge/<v>/client-extra.jar.
"""
import io
import sys
import zipfile

from PIL import Image, ImageOps

DARK = 0.45      # outline brightness against the plank colour
INSIDE = 0.45    # the inside of the lid, seen when open, inside a lit plank rim as vanilla's
FLOOR = 0.12     # the floor inside the chest: near black, inside the same rim


def block(jar, name):
    with jar.open(f"assets/minecraft/textures/block/{name}.png") as f:
        return Image.open(io.BytesIO(f.read())).convert("RGBA")


def framed(fill, trim, w, h, ox, oy, dark, corners=None, shade=1.0, inner=1.0):
    img = Image.new("RGBA", (w, h))
    for y in range(h):
        for x in range(w):
            edge = x in (0, w - 1) or y in (0, h - 1)
            if corners is not None and x in (0, 1, w - 2, w - 1) and y in (0, 1, h - 2, h - 1):
                px = corners.getpixel(((x + ox) % 16, (y + oy) % 16))
            else:
                px = (trim if edge else fill).getpixel(((x + ox) % 16, (y + oy) % 16))
                if edge and dark:
                    px = tuple(int(c * dark) for c in px[:3]) + (255,)
            edge = x in (0, w - 1) or y in (0, h - 1)
            f = shade * (1.0 if edge else inner)
            px = tuple(int(c * f) for c in px[:3]) + (255,)
            img.putpixel((x, y), px)
    return img


def put(sheet, face, x, y):
    sheet.paste(ImageOps.flip(face), (x, y))


def build(jar_path):
    with zipfile.ZipFile(jar_path) as jar:
        oak, gold, iron = block(jar, "dark_oak_planks"), block(jar, "gold_block"), block(jar, "iron_block")
    sheet = Image.new("RGBA", (64, 64), (0, 0, 0, 0))

    # Lid: 14x5x14 box at (0, 0). Outer top and inner underside, then the four sides.
    put(sheet, framed(oak, oak, 14, 14, 1, 1, DARK, gold), 28, 0)
    put(sheet, framed(oak, oak, 14, 14, 1, 1, None, inner=INSIDE), 14, 0)
    for x, ox in ((0, 3), (14, 1), (28, 3), (42, 1)):
        put(sheet, framed(oak, oak, 14, 5, ox, 1, DARK, gold), x, 14)

    # Base: 14x10x14 box at (0, 19). The floor seen inside (darker still, as vanilla's is), the
    # underside, then the four sides.
    put(sheet, framed(oak, oak, 14, 14, 1, 1, None, inner=FLOOR), 28, 19)
    put(sheet, framed(oak, oak, 14, 14, 1, 1, DARK, gold), 14, 19)
    for x, ox in ((0, 3), (14, 1), (28, 3), (42, 1)):
        put(sheet, framed(oak, oak, 14, 10, ox, 6, DARK, gold), x, 33)

    # Lock: 2x4x1 box at (0, 0): iron, with a lighter face.
    for x in range(6):
        for y in range(5):
            if (x, y) in ((0, 0), (5, 0)):
                continue
            sheet.putpixel((x, y), tuple(int(c * 0.7) for c in iron.getpixel((x + 5, y + 5))[:3]) + (255,))
    lock = framed(iron, iron, 2, 4, 7, 5, 0.55)
    for x, y in ((0, 1), (1, 1), (0, 2), (1, 2)):
        lock.putpixel((x, y), iron.getpixel((7 + x, 7 + y)))
    put(sheet, lock, 1, 1)
    return sheet


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    build(sys.argv[1]).save(sys.argv[2])
    print("wrote", sys.argv[2])

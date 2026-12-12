#!/usr/bin/env python3
"""Builds the Dungeon Chest screen texture from vanilla 1.21.1's chest screen (generic_54.png).

Layout (matches DungeonChestMenu): the title band and one row of nine slots, then a band holding the
four key slots and the emerald slot (Swap is drawn by the game to their right), then vanilla's player
inventory.

    python3 -I scripts/dungeon-chest/build-gui.py <client-extra.jar> <out.png>
"""
import io
import sys
import zipfile

from PIL import Image

TOP = 17          # title band in generic_54
ROW = 18          # one slot row
BAND = 23         # the key and emerald slots' band: 35..58
KEY_FRAME_Y = 4   # slot frames inside the band (items at 40 = 35 + 4 + 1)
FRAME_XS = (7, 25, 43, 61, 87)  # four key slots, then the emerald slot (items at x + 1)
INVENTORY = 97    # vanilla's inventory section, the bottom of generic_54
WIDTH = 176


def build(jar_path):
    with zipfile.ZipFile(jar_path) as jar:
        with jar.open("assets/minecraft/textures/gui/container/generic_54.png") as f:
            src = Image.open(io.BytesIO(f.read())).convert("RGBA")
    out = Image.new("RGBA", (256, 256), (0, 0, 0, 0))
    out.paste(src.crop((0, 0, WIDTH, TOP + ROW)), (0, 0))
    plain = src.crop((0, TOP - 1, WIDTH, TOP))            # a row of background with the side borders
    for y in range(BAND):
        out.paste(plain, (0, TOP + ROW + y))
    key_frame = src.crop((7, TOP, 7 + ROW, TOP + ROW))    # vanilla's first slot frame
    for x in FRAME_XS:
        out.paste(key_frame, (x, TOP + ROW + KEY_FRAME_Y))
    inv_top = 6 * ROW + TOP                                # where generic_54's inventory section starts
    out.paste(src.crop((0, inv_top, WIDTH, inv_top + INVENTORY)), (0, TOP + ROW + BAND))
    return out


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    build(sys.argv[1]).save(sys.argv[2])
    print("wrote", sys.argv[2])

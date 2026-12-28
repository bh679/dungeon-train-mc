#!/usr/bin/env python3
"""Build the first version of the endless graveyard room, graveyard.nbt.

One copy is 14 x 10 x 14: grass, a dirt path along the train's direction, nine graves with blank signs, and sky for a
roof. The signs stay blank on disk; the room's Gravestones setting writes them in game (PortalRoomGravestones).

This was only the starting point. Once the room has been restyled in the editor the file is that author's, so this
never writes over a template that differs from what it would build.

    python3 scripts/portal/make-graveyard-room.py
"""

import gzip
import sys
from pathlib import Path

from nbt import COMPOUND, INT, LIST, STRING, Tag, get, read, write

ROOMS = (Path(__file__).resolve().parents[2]
         / "src/main/resources/data/dungeontrain/portals/room")
TARGET = ROOMS / "graveyard.nbt"

LENGTH, HEIGHT, WIDTH = 14, 10, 14
PATH = (6, 7)  # the two rows a door's middle opens onto

AIR = "minecraft:air"
GRASS = "minecraft:grass_block[snowy=false]"
FENCE = "minecraft:spruce_fence"


def state(text):
    """`name[key=value,...]` as a palette entry."""
    name, _, props = text.partition("[")
    entry = [("Name", Tag(STRING, name))]
    if props:
        pairs = sorted(p.split("=") for p in props.rstrip("]").split(","))
        entry.insert(0, ("Properties", Tag(COMPOUND, [(k, Tag(STRING, v)) for k, v in pairs])))
    return Tag(COMPOUND, entry)


def sign_nbt():
    blank = Tag(LIST, (STRING, [Tag(STRING, '""') for _ in range(4)]))
    side = [("color", Tag(STRING, "black")), ("has_glowing_text", Tag(1, 0)), ("messages", blank)]
    return Tag(COMPOUND, [("back_text", Tag(COMPOUND, side)), ("front_text", Tag(COMPOUND, side)),
                          ("id", Tag(STRING, "minecraft:sign")), ("is_waxed", Tag(1, 0))])


def headstone(cells, x, z, south, stone, wood, parts, sign_up, cap=None):
    """A stone of `parts` (side, up) at x, z facing the path, its sign, and the turned earth before it."""
    facing, step = ("south", 1) if south else ("north", -1)
    for side, up in parts:
        cells[(x + side, 1 + up, z)] = stone
    cells[(x, 1 + sign_up, z + step)] = f"minecraft:{wood}_wall_sign[facing={facing},waterlogged=false]"
    if cap:
        cells[(x, 1 + max(up for _, up in parts) + 1, z)] = cap
    for n in (1, 2):
        cells[(x, 0, z + step * n)] = "minecraft:podzol[snowy=false]"


def build():
    cells = {(x, 0, z): "minecraft:dirt_path" if z in PATH else GRASS for x in range(LENGTH) for z in range(WIDTH)}
    for x in range(LENGTH):
        for z in range(WIDTH):
            cells[(x, HEIGHT - 1, z)] = "dungeontrain:skybox_surface"
    for x, z in ((1, 6), (5, 7), (8, 6), (12, 7)):
        cells[(x, 0, z)] = "minecraft:coarse_dirt"

    one, two = [(0, 0)], [(0, 0), (0, 1)]
    tee = two + [(-1, 1), (1, 1)]
    cross = tee + [(0, 2)]
    slab = "minecraft:{}_slab[type=bottom,waterlogged=false]".format
    headstone(cells, 1, 2, True, "minecraft:stone_bricks", "spruce", two, 1, slab("stone_brick"))
    headstone(cells, 5, 2, True, "minecraft:polished_andesite", "oak", cross, 1)
    headstone(cells, 8, 2, True, "minecraft:mossy_cobblestone", "dark_oak", one, 0, slab("mossy_cobblestone"))
    headstone(cells, 11, 2, True, "minecraft:chiseled_stone_bricks", "spruce", two, 1)
    headstone(cells, 2, 11, False, "minecraft:cracked_stone_bricks", "oak", one, 0, slab("stone_brick"))
    headstone(cells, 5, 11, False, "minecraft:polished_deepslate", "birch", two, 1, slab("polished_deepslate"))
    headstone(cells, 8, 11, False, "minecraft:tuff_bricks", "spruce", tee, 1)
    headstone(cells, 12, 11, False, "minecraft:mossy_stone_bricks", "dark_oak", two, 1, slab("mossy_stone_brick"))
    # A poor man's grave: a stick in the ground, no stone.
    cells[(13, 1, 4)] = "minecraft:oak_sign[rotation=1,waterlogged=false]"
    cells[(13, 0, 4)] = "minecraft:podzol[snowy=false]"

    # A low fence with gaps between one copy's plots and the next, and lamps by the path.
    for x in range(LENGTH):
        if x in (3, 10):
            continue
        west, east = x - 1 not in (-1, 3, 10), x + 1 not in (3, 10, LENGTH)
        cells[(x, 1, 0)] = (f"{FENCE}[east={str(east).lower()},north=false,south=false,"
                            f"waterlogged=false,west={str(west).lower()}]")
    for x, z in ((3, 5), (10, 8)):
        cells[(x, 1, z)] = ("minecraft:cobblestone_wall[east=none,north=none,south=none,up=true,"
                            "waterlogged=false,west=none]")
        cells[(x, 2, z)] = "minecraft:soul_lantern[hanging=false,waterlogged=false]"

    for (x, z), plant in {(3, 3): "short_grass", (6, 4): "short_grass", (9, 3): "dead_bush", (12, 5): "poppy",
                          (0, 9): "short_grass", (3, 9): "oxeye_daisy", (6, 10): "dead_bush", (10, 10): "short_grass",
                          (4, 13): "short_grass", (11, 13): "short_grass", (0, 5): "azure_bluet"}.items():
        ground = "minecraft:coarse_dirt" if plant == "dead_bush" else cells[(x, 0, z)]
        cells[(x, 0, z)] = ground
        cells[(x, 1, z)] = f"minecraft:{plant}"

    palette, index, blocks = [], {}, []
    for y in range(HEIGHT):
        for z in range(WIDTH):
            for x in range(LENGTH):
                text = cells.get((x, y, z), AIR)
                if text not in index:
                    index[text] = len(palette)
                    palette.append(state(text))
                block = [("pos", Tag(LIST, (INT, [Tag(INT, x), Tag(INT, y), Tag(INT, z)]))),
                         ("state", Tag(INT, index[text]))]
                if "_sign[" in text:
                    block.append(("nbt", sign_nbt()))
                blocks.append(Tag(COMPOUND, block))
    _, template = read(gzip.decompress((ROOMS / "paths.nbt").read_bytes()))
    return Tag(COMPOUND, [
        ("size", Tag(LIST, (INT, [Tag(INT, LENGTH), Tag(INT, HEIGHT), Tag(INT, WIDTH)]))),
        ("entities", Tag(LIST, (0, []))),
        ("blocks", Tag(LIST, (COMPOUND, blocks))),
        ("palette", Tag(LIST, (COMPOUND, palette))),
        ("DataVersion", get(template, "DataVersion")),
    ])


def main():
    data = write("", build())
    if TARGET.exists():
        if gzip.decompress(TARGET.read_bytes()) == data:
            print("graveyard.nbt is as built")
            return
        print("graveyard.nbt has been changed since it was built; leaving it alone")
        sys.exit(1)
    TARGET.write_bytes(gzip.compress(data, mtime=0))
    print("wrote graveyard.nbt")


if __name__ == "__main__":
    main()

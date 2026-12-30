#!/usr/bin/env python3
"""Build the first live room, meeting.nbt: a room two worlds can share.

15 x 7 x 13, a quiet stone hall: dark oak floor, a carpet in the middle, four pillars, hanging
lanterns, and two benches facing each other across the middle. Doorways are one wide and two tall in
the middle of each end wall, as in default.nbt.

A live room has to be the same room after a half turn about its centre (PortalLiveRoomCheck), so
every block here is placed together with its turned partner: the room cannot come out lopsided. It
holds nothing with a life of its own: no chest, no water, no fire, no mobs.

Like the graveyard, this is only the starting point. Once the room has been restyled in the editor
the file is that author's, so this never writes over a template that differs from what it would build.

    python3 scripts/portal/make-live-room.py
"""

import gzip
import sys
from pathlib import Path

from nbt import COMPOUND, INT, LIST, STRING, Tag, get, read, write

ROOMS = (Path(__file__).resolve().parents[2]
         / "src/main/resources/data/dungeontrain/portals/room")
TARGET = ROOMS / "meeting.nbt"

LENGTH, HEIGHT, WIDTH = 15, 7, 13
MID_X, MID_Z = LENGTH // 2, WIDTH // 2

AIR = "minecraft:air"
WALL = "minecraft:stone_bricks"
BAND = "minecraft:polished_andesite"
FLOOR = "minecraft:dark_oak_planks"
ROOF = "minecraft:deepslate_tiles"
PILLAR = "minecraft:polished_deepslate"
LANTERN = "minecraft:lantern[hanging=true,waterlogged=false]"
BENCH = "minecraft:spruce_stairs[facing={},half=bottom,shape=straight,waterlogged=false]"

OPPOSITE = {"north": "south", "south": "north", "east": "west", "west": "east"}


def state(text):
    """`name[key=value,...]` as a palette entry."""
    name, _, props = text.partition("[")
    entry = [("Name", Tag(STRING, name))]
    if props:
        pairs = sorted(p.split("=") for p in props.rstrip("]").split(","))
        entry.insert(0, ("Properties", Tag(COMPOUND, [(k, Tag(STRING, v)) for k, v in pairs])))
    return Tag(COMPOUND, entry)


def turned(text):
    """The same block after a half turn. Only `facing` changes among the states used here."""
    name, _, props = text.partition("[")
    if not props:
        return text
    pairs = [p.split("=") for p in props.rstrip("]").split(",")]
    return name + "[" + ",".join(f"{k}={OPPOSITE.get(v, v) if k == 'facing' else v}" for k, v in pairs) + "]"


def put(cells, x, y, z, text):
    """Place a block and its partner on the far side of the room's centre."""
    cells[(x, y, z)] = text
    cells[(LENGTH - 1 - x, y, WIDTH - 1 - z)] = turned(text)


def build():
    cells = {}
    for x in range(LENGTH):
        for z in range(WIDTH):
            put(cells, x, 0, z, FLOOR)
            put(cells, x, HEIGHT - 1, z, ROOF)
            if x in (0, LENGTH - 1) or z in (0, WIDTH - 1):
                for y in range(1, HEIGHT - 1):
                    put(cells, x, y, z, BAND if y == 4 else WALL)

    # A doorway in the middle of each end wall, one wide and two tall.
    for y in (1, 2):
        put(cells, 0, y, MID_Z, AIR)

    # Four pillars, floor to roof.
    for y in range(1, HEIGHT - 1):
        put(cells, 4, y, 3, PILLAR)
        put(cells, 4, y, WIDTH - 4, PILLAR)

    # Lanterns under the roof: over the benches, over each way in, and in the corners.
    for x, z in ((MID_X, 3), (3, MID_Z), (2, 2), (2, WIDTH - 3)):
        put(cells, x, HEIGHT - 2, z, LANTERN)

    # Two benches facing each other across the middle, a fern at each end.
    for x in (MID_X - 1, MID_X, MID_X + 1):
        put(cells, x, 1, 2, BENCH.format("north"))
    put(cells, MID_X - 2, 1, 2, "minecraft:potted_fern")
    put(cells, MID_X + 2, 1, 2, "minecraft:potted_fern")

    # A carpet in the middle, red with a grey rim.
    for dx in range(-3, 4):
        for dz in range(-3, 4):
            far = dx * dx + dz * dz
            if far <= 2:
                put(cells, MID_X + dx, 1, MID_Z + dz, "minecraft:red_carpet")
            elif far <= 8:
                put(cells, MID_X + dx, 1, MID_Z + dz, "minecraft:light_gray_carpet")

    palette, index, blocks = [], {}, []
    for y in range(HEIGHT):
        for z in range(WIDTH):
            for x in range(LENGTH):
                text = cells.get((x, y, z), AIR)
                if text not in index:
                    index[text] = len(palette)
                    palette.append(state(text))
                blocks.append(Tag(COMPOUND, [
                    ("pos", Tag(LIST, (INT, [Tag(INT, x), Tag(INT, y), Tag(INT, z)]))),
                    ("state", Tag(INT, index[text]))]))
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
            print("meeting.nbt is as built")
            return
        print("meeting.nbt has been changed since it was built; leaving it alone")
        sys.exit(1)
    TARGET.write_bytes(gzip.compress(data, mtime=0))
    print("wrote meeting.nbt")


if __name__ == "__main__":
    main()

#!/usr/bin/env python3
"""Author data/dungeontrain/contents/memorial.nbt: the fixed parts of a Live chat memorial room.

A 7 x 5 x 5 pen interior, x the way the reader walks: a lectern facing them, and the headstone behind the
grave with a sign and a head on it. The grass, grave, flowers, book, name and barrel are put in by
MemorialRoomDresser, which finds the lectern, sign and head by what they are. Run from the repo root.
"""
import os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import nbt
from nbt import S, I, C, L

OUT = 'src/main/resources/data/dungeontrain/contents/memorial.nbt'
SIZE = [7, 5, 5]
BLOCKS = [
    ((2, 0, 2), 'minecraft:lectern', {'facing': 'west', 'has_book': 'false', 'powered': 'false'}, 'minecraft:lectern'),
    ((4, 0, 2), 'minecraft:dark_oak_wall_sign', {'facing': 'west', 'waterlogged': 'false'}, 'minecraft:sign'),
    ((5, 0, 2), 'minecraft:mossy_stone_bricks', None, None),
    ((5, 1, 2), 'minecraft:player_head', {'powered': 'false', 'rotation': '12'}, 'minecraft:skull'),
]

if os.path.exists(OUT) and '--force' not in sys.argv:
    sys.exit(f'kept {OUT} (authored in the editor from here on; pass --force to regenerate)')
palette, blocks = [], []
for i, (pos, name, props, entity) in enumerate(BLOCKS):
    state = {'Name': S(name)}
    if props:
        state['Properties'] = C({k: S(v) for k, v in props.items()})
    palette.append(state)
    block = {'pos': L(3, list(pos)), 'state': I(i)}
    if entity:
        block['nbt'] = C({'id': S(entity)})
    blocks.append(block)
nbt.write(OUT, {'size': L(3, SIZE), 'entities': L(10, []), 'blocks': L(10, blocks), 'palette': L(10, palette),
                'DataVersion': I(3955)})
print('wrote', OUT)

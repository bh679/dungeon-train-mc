#!/usr/bin/env python3
"""Author data/dungeontrain/contents/memorial.nbt and its block variants: the fixed parts of a Live chat memorial room.

A 7 x 5 x 5 pen interior, x the way the reader walks: a lectern facing them, and the headstone behind the
grave with a sign and a head on it. The grave and the path up to the lectern are floor, which a template cannot
hold, so they stand one block up here (one block for the whole grave) and MemorialRoomDresser sinks them. It also puts in the grass, flowers, book,
name and barrel, and finds the lectern, sign and head by what they are. Run from the repo root.
"""
import json, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import nbt
from nbt import S, I, C, L

OUT = 'src/main/resources/data/dungeontrain/contents/memorial.nbt'
VARIANTS = OUT.replace('.nbt', '.variants.json')
SIZE = [7, 5, 5]
HEADSTONES = ['mossy_stone_bricks', 'stone_bricks', 'cracked_stone_bricks', 'chiseled_stone_bricks',
              'mossy_cobblestone', 'cobblestone', 'polished_andesite', 'deepslate_bricks']
THIN = ['cobblestone_wall', 'mossy_cobblestone_wall', 'stone_brick_wall', 'mossy_stone_brick_wall', 'deepslate_brick_wall',
        'dark_oak_fence', 'spruce_fence', 'nether_brick_fence']
FULL_WEIGHT = 2
# Not plain dirt: the grass around it would grow over the grave.
GRAVES = ['coarse_dirt', 'rooted_dirt', 'podzol[snowy=false]', 'dirt_path', 'moss_block', 'mud']
NO_PATH = 'dungeontrain:variant_placeholder'
BLOCKS = [
    ((0, 0, 2), 'minecraft:dirt_path', None, None),
    ((1, 0, 2), 'minecraft:dirt_path', None, None),
    ((3, 0, 2), 'minecraft:coarse_dirt', None, None),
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
graves = [f'minecraft:{g}' for g in GRAVES]
path = ['minecraft:dirt_path', NO_PATH]
cells = {
    '5,0,2': [{'state': f'minecraft:{h}', 'weight': FULL_WEIGHT} for h in HEADSTONES]
             + [f'minecraft:{h}' for h in THIN],
    '3,0,2': graves,
    '0,0,2': {'lockId': 1, 'states': path}, '1,0,2': {'lockId': 1, 'states': path},
}
rows = ',\n'.join(f'    "{cell}": {json.dumps(entry)}' for cell, entry in cells.items())
with open(VARIANTS, 'w') as f:
    f.write('{\n  "schemaVersion": 10,\n  "variants": {\n' + rows + '\n  }\n}\n')
print('wrote', OUT, 'and', VARIANTS)

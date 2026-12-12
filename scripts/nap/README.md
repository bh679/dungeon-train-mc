# Nap sky geometry

`src/main/resources/assets/dungeontrain/nap/sky.json` is the shape of the perks constellation, drawn
behind the nap farewell's "a life ongoing" page (`client/nap/NapSky*`). It holds positions and the
solid (requirement) lines only: no perk ids, names or descriptions, so the page hints at the map
without showing a perk.

- `stars`: `[x, y, tier]` in the editor's 800 x 800 space; index 0 is the Engine at the centre.
- `lines`: `[a, b]` star indices joined by a requirement line, plus every Engine line (a dashed Engine
  line opens once its class is revealed, `PerkTree#classRevealed`).

When the perks map changes, regenerate it (`regen_sky.py`; the local 3D Engine Star editor runs it on
every Save that moves a star):

```bash
python3 scripts/nap/regen_sky.py                     # from this checkout's tree.json
git show origin/dev/perks:src/main/resources/data/dungeontrain/perks/tree.json > /tmp/tree.json
python3 scripts/nap/regen_sky.py --tree /tmp/tree.json   # from another branch's tree
```

Where perks are on, a past life with a perk record draws the perks it activated, and this life draws the
perks activated so far (`NapSkyLives`, `NapSkyPaths#fromStars`). A perk is matched to its star by
position (`NapSkyStars`), so **regenerate this file whenever `tree.json` positions change**:
`NapSkyLivesTest#everyPerkHasAStar` fails until you do. Lives from before perks, and every life while
perks are off, still get generated paths (`NapSkyPaths#pastLife`).

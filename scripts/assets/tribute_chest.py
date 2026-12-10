"""The Tribute Chest's faces: the tribute vault pressed into a chest of solid metal.

A stone lid like the vault's frame over an iron body with the vault's cage stamped into it (bars
raised, windows sunk, nothing see-through), the locomotive's smokebox door as the latch with its
headlamp lit yellow, and the vault's yellow light bar along the foot. The lid's top is a pressed
grid with the stepped grain vanilla gives its metals; the walls stay clean.

The model (``build-green-vault.py`` ``chest_outputs``) is a 14x14x14 box: the walls show texture
pixels 1..14 across and 2..15 down, the top 1..14 both ways. Rows use ``tribute_vault``'s palette
plus the sunk panels' walls (``S`` shadowed, ``L`` lit) and floor (``G``).
"""
from __future__ import annotations

import tribute_vault as vault

PALETTE = {**vault.PALETTE, "S": "#1e2024", "L": "#303339", "G": "#282a30"}

FRONT = (
    "................",
    "................",
    ".aaaaaaaaaaaaaa.",
    ".abggbggggbggba.",
    ".cbbcb1221bcbbc.",
    ".cccc21YY12cccc.",
    ".33332133123333.",
    ".13SS21ll12SS31.",
    ".13SL32ll23SL31.",
    ".12221344312221.",
    ".13SS321123SS31.",
    ".13SL321123SL31.",
    ".23222211222232.",
    ".abcWYYYYOPPcba.",
    ".bgcYOOYYOOPcgb.",
    ".qqqqrqrrrqqqqq.",
)
# The back and both sides: the front without its latch.
SIDE = (
    "................",
    "................",
    ".aaaaaaaaaaaaaa.",
    ".abggbggggbggba.",
    ".cbbcbccccbcbbc.",
    ".cccccccccccccc.",
    ".33333333333333.",
    ".13SS212212SS31.",
    ".13SL322223SL31.",
    ".12221244212221.",
    ".13SS321123SS31.",
    ".13SL321123SL31.",
    ".23222211222232.",
    ".abcWYYYYOPPcba.",
    ".bgcYOOYYOOPcgb.",
    ".qqqqrqrrrqqqqq.",
)
# The lid's top: a stone rim round a pressed grid, bars raised and panels sunk.
TOP = (
    "................",
    ".aaaaaaaaaaaaaa.",
    ".a111111111112c.",
    ".a144414414442c.",
    ".a14G314314G32c.",
    ".a143314314332c.",
    ".a111111111112c.",
    ".a144414414442c.",
    ".a143314314332c.",
    ".a111111111112c.",
    ".a144414414442c.",
    ".a14G314314G32c.",
    ".a143314314332c.",
    ".a222222222222c.",
    ".accccccccccccc.",
    "................",
)
# The lid's grain: a pixel steps GRAIN darker or lighter (a fifth of pixels each way), a rare fleck
# FLECK lighter, over a faint light-from-top-left slope.
GRAIN, FLECK, SLOPE, SEED = 5, 9, 0.35, 3


def _rgba(ch: str) -> tuple[int, int, int, int]:
    return vault._rgba(vault.IRON[int(ch) - 1] if ch.isdigit() else PALETTE[ch])


def paint(rows):
    from PIL import Image

    assert len(rows) == 16 and all(len(r) == 16 for r in rows), rows
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch != ".":
                img.putpixel((x, y), _rgba(ch))
    return img


def _noise(x: int, y: int, salt: int) -> float:
    h = (x * 374761393 + y * 668265263 + salt * 2147483647) & 0xFFFFFFFF
    h = ((h ^ (h >> 13)) * 1274126177) & 0xFFFFFFFF
    return (h ^ (h >> 16)) / 0xFFFFFFFF


def grained(img):
    out = img.copy()
    px = out.load()
    for y in range(out.height):
        for x in range(out.width):
            r, g, b, a = px[x, y]
            if a == 0:
                continue
            n = _noise(x, y, SEED)
            step = -GRAIN if n < 0.2 else GRAIN if n > 0.82 else 0
            k = step + (FLECK if n > 0.975 else 0) + round((15 - x - y) * SLOPE)
            px[x, y] = (*(max(0, min(255, c + k)) for c in (r, g, b)), a)
    return out


def faces(read) -> dict:
    """The chest's faces by name; ``read(name)`` gives vanilla's ``block/<name>.png`` bytes."""
    import io

    from PIL import Image

    return {
        "front": paint(FRONT),
        "side": paint(SIDE),
        "top": grained(paint(TOP)),
        "bottom": Image.open(io.BytesIO(read("vault_bottom"))).convert("RGBA"),
    }

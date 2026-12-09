"""The tribute vault's faces: a locomotive in place of vanilla's figure.

Mojang's two vaults share the stone frame and cage; the ominous one differs from the trial one in
its figure (shape and material), its top plate, and the colour of its lights. The tribute vault
follows that rule: vanilla's frame and see-through cage windows, a dark-iron locomotive front for
the figure (headlamp, smokebox door, cowcatcher, buffers), a smokestack on the top plate, and
yellow where vanilla puts its accent colour: the headlamp and the light bar.

Like vanilla's figure the locomotive's mouth opens when the vault is active (a two-pixel slit down
the smokebox door); inactive and ejecting show the closed door, ejecting with the headlamp lit.

Rows are 16 characters, one per pixel: digits 1..4 are the iron (light to dark), ``.`` is
transparent, every other letter is in ``PALETTE``. Called from ``build-green-vault.py``.
"""
from __future__ import annotations

import io

IRON = ("#5f646b", "#454950", "#303339", "#1e2024")
PALETTE = {
    # vanilla's frame, cage and mouth colours
    "a": "#6c716b", "b": "#586058", "c": "#373b35", "g": "#454a42", "q": "#323540", "r": "#2c2d3b",
    "h": "#101d25", "i": "#182c39", "e": "#406278", "f": "#2a4455",
    "l": "#0c0a15", "m": "#251f2e",
    # the tribute yellow, lit and unlit
    "W": "#fff3a8", "Y": "#ffd43b", "O": "#e6a800", "P": "#a87400", "Z": "#5e4a12",
    # vanilla's unlit light bar
    "C": "#afc9c9", "D": "#9db6b6", "E": "#819a9b", "v": "#6f8282",
}
UNLIT = str.maketrans({"Y": "Z", "W": "Z", "O": "Z"})

HEAD = (
    "ababc12YY21cbaba",
    "ggbc21OYYO12cbgg",
    "gccc12211221cccg",
    "ihhh21444412hhhi",
)
MOUTH_OPEN = (
    "fh..213ll312..hf",
    "fi..214ll412..hf",
    "eiif223ll322fihe",
    "eh..321ll123..he",
    "ei.4321ll1234.he",
    "eiif3h2mm2h3fihf",
    "fh...h3443h...hi",
)
MOUTH_SHUT = (
    "fh..21344312..hf",
    "fi..21411412..hf",
    "eiif22344322fihe",
    "eh..32144123..he",
    "ei.4321111234.he",
    "eiif3h2112h3fihf",
    "fh...h3443h...hi",
)
BASE = ("eh...ihhhhi...hf", "fhhiiifeefiiihhi")
LIGHT_ON = ("aabcWWYYYOPPcbaa", "bggcYOOYYYOPcggb")
LIGHT_OFF = ("aabcCCDDDEvvcbaa", "bggcDEEDDDEvcggb")
FLOOR = "qqqqqrqrrrrrqqqq"

FRONTS = {
    "front_on": HEAD + MOUTH_OPEN + BASE + LIGHT_ON + (FLOOR,),
    "front_off": tuple(r.translate(UNLIT) for r in HEAD + MOUTH_SHUT) + BASE + LIGHT_OFF + (FLOOR,),
    "front_ejecting": HEAD + MOUTH_SHUT + BASE + LIGHT_ON + (FLOOR,),
}

# The top plate (pixels 2..13), mirrored from its top-left quarter: the smokestack seen from above.
STACK_QUARTER = ("434343", "3h2222", "421111", "32144h", "42141h", "3214hl")
# The open top keeps vanilla's opening: these colours of vanilla's ejecting top are the hole.
HOLE = {(0x0C, 0x0A, 0x15), (0x12, 0x0F, 0x1B), (0x05, 0x04, 0x0E), (0x25, 0x1F, 0x2E)}


def _rgba(hex_colour: str) -> tuple[int, int, int, int]:
    return int(hex_colour[1:3], 16), int(hex_colour[3:5], 16), int(hex_colour[5:7], 16), 255


def _colour(ch: str) -> tuple[int, int, int, int]:
    return _rgba(IRON[int(ch) - 1]) if ch.isdigit() else _rgba(PALETTE[ch])


def paint(rows):
    from PIL import Image

    assert len(rows) == 16 and all(len(r) == 16 for r in rows), rows
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch != ".":
                img.putpixel((x, y), _colour(ch))
    return img


def plate() -> list[str]:
    return ["".join(STACK_QUARTER[min(y, 11 - y)][min(x, 11 - x)] for x in range(12)) for y in range(12)]


def top(vanilla_top_png: bytes):
    from PIL import Image

    img = Image.open(io.BytesIO(vanilla_top_png)).convert("RGBA")
    for y, row in enumerate(plate()):
        for x, ch in enumerate(row):
            img.putpixel((x + 2, y + 2), _colour(ch))
    return img


def top_open(vanilla_top_png: bytes, vanilla_ejecting_png: bytes):
    """Vanilla's opening cut out of the stack plate, its rim lit on the far side and shaded on the near."""
    from PIL import Image

    van = Image.open(io.BytesIO(vanilla_ejecting_png)).convert("RGBA")
    out = top(vanilla_top_png)
    inside = [(x, y) for y in range(2, 14) for x in range(2, 14)]
    holes = {(x, y) for x, y in inside if van.getpixel((x, y))[:3] in HOLE}
    for x, y in holes:
        out.putpixel((x, y), van.getpixel((x, y)))
    for x, y in inside:
        if (x, y) in holes:
            continue
        if any((x + dx, y + dy) in holes for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))):
            lit = (x - 1, y) in holes or (x, y - 1) in holes
            out.putpixel((x, y), _rgba(IRON[0] if lit else IRON[3]))
    return out


def side_on(vanilla_side_png: bytes):
    """Vanilla's side with the light bar in tribute yellow."""
    from PIL import Image

    img = Image.open(io.BytesIO(vanilla_side_png)).convert("RGBA")
    for y, row in ((13, LIGHT_ON[0]), (14, LIGHT_ON[1])):
        for x, ch in enumerate(row):
            img.putpixel((x, y), _colour(ch))
    return img


def faces(read) -> dict:
    """Every tribute vault face, by name; ``read(name)`` gives vanilla's ``block/<name>.png`` bytes."""
    from PIL import Image

    out = {name: paint(rows) for name, rows in FRONTS.items()}
    out["side_on"] = side_on(read("vault_side_on"))
    out["side_off"] = Image.open(io.BytesIO(read("vault_side_off"))).convert("RGBA")
    out["top"] = top(read("vault_top"))
    out["top_ejecting"] = top_open(read("vault_top"), read("vault_top_ejecting"))
    out["bottom"] = Image.open(io.BytesIO(read("vault_bottom"))).convert("RGBA")
    return out

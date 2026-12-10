"""The Tribute Key's texture: vanilla's trial key with the tribute vault for a head.

Vanilla's keys carry their vault's face as the head. This one keeps the trial key's shape, draws the
head in the tribute vault's dark iron with its yellow light bar set in as a visor, and recolours the
copper blade to gold, shade for shade.
"""
from __future__ import annotations

# Rows 0..7, the head; the blade below them is vanilla's, recoloured. B and C are the blade's
# shades 3 and 4 (dark to light) where the neck meets the head.
HEAD = (
    ".....aaaaab.....",
    "....acddefcb....",
    "....aefffffb....",
    "....ahWYYOhb....",
    "....afcdfcfb....",
    ".....hchhcb.....",
    ".....bhBBhb.....",
    ".....hbCBbh.....",
)
PALETTE = {
    "a": "#303339", "b": "#1e2024", "c": "#454950", "d": "#8a8f96", "e": "#6b7078", "f": "#5f646b",
    "h": "#26292e", "W": "#fff3a8", "Y": "#ffd43b", "O": "#e6a800",
}
# Vanilla's copper blade, dark to light, and the gold that replaces each shade.
COPPER = ("#54281a", "#6d3421", "#84432d", "#9a5038", "#c15a36", "#d67b5b", "#fc9982")
GOLD = ("#5a3d06", "#7a5509", "#946b10", "#a87c14", "#d4a21c", "#f0c43a", "#ffe27a")


def _rgb(hex_colour: str) -> tuple[int, int, int]:
    return tuple(int(hex_colour[i:i + 2], 16) for i in (1, 3, 5))


def key(trial_key_png: bytes):
    """The key's 16x16 texture from vanilla's ``item/trial_key.png`` bytes."""
    import io

    from PIL import Image

    vanilla = Image.open(io.BytesIO(trial_key_png)).convert("RGBA")
    assert vanilla.size == (16, 16), vanilla.size
    blade = {_rgb(c): (*_rgb(g), 255) for c, g in zip(COPPER, GOLD)}
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    for y in range(len(HEAD), 16):
        for x in range(16):
            pixel = vanilla.getpixel((x, y))
            if pixel[3]:
                assert pixel[:3] in blade, f"unexpected blade colour {pixel} at {x},{y}"
                img.putpixel((x, y), blade[pixel[:3]])
    neck = {"B": GOLD[2], "C": GOLD[3]}
    for y, row in enumerate(HEAD):
        for x, ch in enumerate(row):
            if ch != ".":
                img.putpixel((x, y), (*_rgb(neck.get(ch) or PALETTE[ch]), 255))
    return img

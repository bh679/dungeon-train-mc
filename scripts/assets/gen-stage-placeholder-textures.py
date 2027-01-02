#!/usr/bin/env python3
"""Generate the 16x16 textures for the stage placeholder blocks.

Deliberately flat, obviously-not-vanilla tiles so a placeholder that ever reaches a live train is
visible at a glance: a grey family for the solid / stairs / slab / button / plate slots with the
slot number stamped on (and a kind letter for the stone set), and a brown family for the wood set (planks, log side + end, door halves,
trapdoor), plus a green leaves tile. Full-cube placeholders get separate side / top / bottom tiles: a
up-arrow on the sides, a T on top and a B underneath, so the editor shows which way is up. A clay / pale family covers the terracotta /
concrete colour slots (T / C plus P, S, B), a teal tile the glazed terracotta (GT), and half-transparent
tiles the glass (G plus P / S) with a pane edge strip. Re-run after changing the palette or the catalogue in StagePlaceholderBlocks:

    python3 scripts/assets/gen-stage-placeholder-textures.py

Writes to src/main/resources/assets/dungeontrain/textures/block/, textures/item/, textures/entity/signs/ and
textures/gui/hanging_signs/.
"""
from __future__ import annotations

import sys
from pathlib import Path

try:
    from PIL import Image, ImageDraw
except ImportError:  # pragma: no cover
    sys.exit("Pillow is required: pip install pillow")

ROOT = Path(__file__).resolve().parents[2]
BLOCK_DIR = ROOT / "src/main/resources/assets/dungeontrain/textures/block"
ITEM_DIR = ROOT / "src/main/resources/assets/dungeontrain/textures/item"
SIGN_DIR = ROOT / "src/main/resources/assets/dungeontrain/textures/entity/signs"
SIGN_GUI_DIR = ROOT / "src/main/resources/assets/dungeontrain/textures/gui/hanging_signs"

SIZE = 16

# 3x5 pixel digits, row-major, '#' = lit.
DIGITS = {
    "0": ["###", "#.#", "#.#", "#.#", "###"],
    "1": [".#.", "##.", ".#.", ".#.", "###"],
    "2": ["###", "..#", "###", "#..", "###"],
    "3": ["###", "..#", "###", "..#", "###"],
    "4": ["#.#", "#.#", "###", "..#", "..#"],
    "5": ["###", "#..", "###", "..#", "###"],
    "6": ["###", "#..", "###", "#.#", "###"],
    "7": ["###", "..#", "..#", "..#", "..#"],
    "8": ["###", "#.#", "###", "#.#", "###"],
    "9": ["###", "#.#", "###", "..#", "###"],
    "S": ["###", "#..", "###", "..#", "###"],
    "W": ["#.#", "#.#", "#.#", "###", "#.#"],
    "L": ["#..", "#..", "#..", "#..", "###"],
    "P": ["###", "#.#", "###", "#..", "#.."],
    "D": ["##.", "#.#", "#.#", "#.#", "##."],
    "T": ["###", ".#.", ".#.", ".#.", ".#."],
    "C": ["###", "#..", "#..", "#..", "###"],
    "B": ["##.", "#.#", "##.", "#.#", "##."],
    "K": ["#.#", "#.#", "##.", "#.#", "#.#"],
    "M": ["#.#", "###", "#.#", "#.#", "#.#"],
    "F": ["###", "#..", "##.", "#..", "#.."],
    "V": ["#.#", "#.#", "#.#", "#.#", ".#."],
    "G": ["###", "#..", "#.#", "#.#", "###"],
}

GREY = (128, 132, 140)
GREY_DARK = (96, 100, 108)
GREY_LIGHT = (160, 164, 172)
INK = (24, 26, 30)

BROWN = (150, 110, 70)
BROWN_DARK = (110, 78, 46)
BROWN_LIGHT = (184, 142, 96)
GREEN = (84, 132, 62)
GREEN_DARK = (58, 96, 42)
GREEN_LIGHT = (116, 164, 88)

CLAY = (160, 92, 64)
CLAY_DARK = (124, 68, 46)
CLAY_LIGHT = (190, 120, 88)
PALE = (196, 198, 204)
PALE_DARK = (160, 162, 170)
PALE_LIGHT = (222, 224, 228)

TEAL = (60, 140, 150)
TEAL_DARK = (40, 104, 112)
TEAL_LIGHT = (96, 176, 184)
GLASS = (170, 210, 230)
GLASS_ALPHA = 110

BARK = (92, 64, 40)
BARK_DARK = (70, 48, 30)


def base_tile(fill, dark, light) -> Image.Image:
    img = Image.new("RGBA", (SIZE, SIZE), fill + (255,))
    d = ImageDraw.Draw(img)
    # Checker-ish noise so the face doesn't read as a flat colour in-game.
    for y in range(SIZE):
        for x in range(SIZE):
            if (x * 7 + y * 13) % 11 == 0:
                d.point((x, y), dark + (255,))
            elif (x * 5 + y * 3) % 13 == 0:
                d.point((x, y), light + (255,))
    # 1px border.
    d.rectangle([0, 0, SIZE - 1, SIZE - 1], outline=dark + (255,))
    return img


def stamp(img: Image.Image, text: str, colour=INK, y0: int = (SIZE - 5) // 2) -> None:
    d = ImageDraw.Draw(img)
    width = len(text) * 4 - 1
    x0 = (SIZE - width) // 2
    for i, ch in enumerate(text):
        glyph = DIGITS[ch]
        for gy, row in enumerate(glyph):
            for gx, cell in enumerate(row):
                if cell == "#":
                    d.point((x0 + i * 4 + gx, y0 + gy), colour + (255,))


def arrow(img: Image.Image, fill, colour, y: int = 1) -> None:
    """Up-pointing triangle, top-centred at row ``y`` (rows y..y+2): which way is up. The noise
    under it is cleared first so the mark reads cleanly."""
    d = ImageDraw.Draw(img)
    d.rectangle([4, y, 11, y + 2], fill=fill + (255,))
    d.line([(7, y), (8, y)], fill=colour + (255,))
    d.line([(6, y + 1), (9, y + 1)], fill=colour + (255,))
    d.line([(5, y + 2), (10, y + 2)], fill=colour + (255,))


def glyph(img: Image.Image, letter: str, x0: int, y0: int, fill, colour) -> None:
    """A 3x5 glyph at (x0, y0) on a cleared 1px margin (kept inside the tile's 1px border)."""
    d = ImageDraw.Draw(img)
    d.rectangle([max(x0 - 1, 1), max(y0 - 1, 1), min(x0 + 3, SIZE - 2), min(y0 + 5, SIZE - 2)],
                fill=fill + (255,))
    for gy, row in enumerate(DIGITS[letter]):
        for gx, cell in enumerate(row):
            if cell == "#":
                d.point((x0 + gx, y0 + gy), colour + (255,))


def corner(img: Image.Image, letter: str, fill, colour) -> None:
    """A 3x5 glyph in the top-right corner, just inside the 1px border."""
    glyph(img, letter, SIZE - 4, 2, fill, colour)


# Tile family → (maker, base fill, mark colour). Marks are stamped like the slot labels: ink,
# except on dark bark where the label itself is light.
FAMILIES = {
    "grey": (lambda label: grey(label), GREY, INK),
    "brown": (lambda label: brown(label), BROWN, INK),
    "green": (lambda label: green(label), GREEN, INK),
    "bark": (lambda label: bark(label), BARK, BROWN_LIGHT),
    "log_end": (lambda label: log_top(), BROWN_LIGHT, INK),
}


def top_bottom_faces(name: str, family: str, label: str, bottom: bool = True) -> None:
    """``<name>_top`` (label + T in the top-right corner) and, unless ``bottom`` is False, ``<name>_bottom`` (label + B)."""
    make, fill, ink = FAMILIES[family]
    for suffix, letter in (("top", "T"), ("bottom", "B"))[: 2 if bottom else 1]:
        face = make(label)
        corner(face, letter, fill, ink)
        write(face, BLOCK_DIR / f"{name}_{suffix}.png")


def cube_faces(name: str, family: str, label: str) -> None:
    """Side / top / bottom tiles for a full-cube placeholder (model parent cube_bottom_top):
    sides carry an up-arrow, the top a T and the bottom a B, all keeping the slot label."""
    make, fill, ink = FAMILIES[family]
    side = make(label)
    arrow(side, fill, ink)
    write(side, BLOCK_DIR / f"{name}_side.png")
    top_bottom_faces(name, family, label)


def half_side(name: str, family: str) -> None:
    """``<name>_half_side`` for slabs and stairs: a slab / step side shows only one 8px half of the
    tile, so each half carries its own arrow (no label — it stays on the top and bottom)."""
    make, fill, ink = FAMILIES[family]
    side = make("")
    arrow(side, fill, ink, y=1)
    arrow(side, fill, ink, y=9)
    write(side, BLOCK_DIR / f"{name}_half_side.png")


def wall_faces(name: str, family: str, label: str) -> None:
    """``<name>_wall_side/_top/_bottom``. A low wall's sides start at row 2, so the arrow sits a
    little lower (label below it); the wall top is only 6-8px wide, so T / B are centred."""
    make, fill, ink = FAMILIES[family]
    side = make("")
    arrow(side, fill, ink, y=3)
    stamp(side, label, y0=8)
    write(side, BLOCK_DIR / f"{name}_wall_side.png")
    for suffix, letter in (("top", "T"), ("bottom", "B")):
        face = make("")
        glyph(face, letter, 6, 5, fill, ink)
        write(face, BLOCK_DIR / f"{name}_wall_{suffix}.png")


def grey(label: str) -> Image.Image:
    img = base_tile(GREY, GREY_DARK, GREY_LIGHT)
    stamp(img, label)
    return img


def brown(label: str) -> Image.Image:
    img = base_tile(BROWN, BROWN_DARK, BROWN_LIGHT)
    stamp(img, label)
    return img


def green(label: str) -> Image.Image:
    img = base_tile(GREEN, GREEN_DARK, GREEN_LIGHT)
    stamp(img, label)
    return img


def clay(label: str) -> Image.Image:
    img = base_tile(CLAY, CLAY_DARK, CLAY_LIGHT)
    stamp(img, label)
    return img


def pale(label: str) -> Image.Image:
    img = base_tile(PALE, PALE_DARK, PALE_LIGHT)
    stamp(img, label)
    return img


def teal(label: str) -> Image.Image:
    img = base_tile(TEAL, TEAL_DARK, TEAL_LIGHT)
    stamp(img, label)
    return img


def glass(label: str) -> Image.Image:
    img = Image.new("RGBA", (SIZE, SIZE), GLASS + (GLASS_ALPHA,))
    ImageDraw.Draw(img).rectangle([0, 0, SIZE - 1, SIZE - 1], outline=GLASS + (255,))
    stamp(img, label)
    return img


def bark(label: str) -> Image.Image:
    img = base_tile(BARK, BARK_DARK, BROWN_DARK)
    d = ImageDraw.Draw(img)
    for x in range(2, SIZE, 4):
        d.line([(x, 1), (x, SIZE - 2)], fill=BARK_DARK + (255,))
    stamp(img, label, colour=BROWN_LIGHT)
    return img


def door(top: bool) -> Image.Image:
    """One half of a panelled door: frame, an inset raised panel, a window on the top half and a
    handle on the bottom half — so the two tiles read as a single tall door."""
    img = Image.new("RGBA", (SIZE, SIZE), BROWN + (255,))
    d = ImageDraw.Draw(img)
    # Frame: left/right stiles always; top rail on the upper tile, bottom rail on the lower.
    d.rectangle([0, 0, 1, SIZE - 1], fill=BROWN_DARK + (255,))
    d.rectangle([SIZE - 2, 0, SIZE - 1, SIZE - 1], fill=BROWN_DARK + (255,))
    if top:
        d.rectangle([0, 0, SIZE - 1, 1], fill=BROWN_DARK + (255,))
    else:
        d.rectangle([0, SIZE - 2, SIZE - 1, SIZE - 1], fill=BROWN_DARK + (255,))
    # Raised panel: light top/left edge, dark bottom/right edge.
    y0, y1 = (4, SIZE - 2) if top else (1, SIZE - 5)
    d.rectangle([4, y0, SIZE - 5, y1], fill=BROWN_LIGHT + (255,))
    d.line([(4, y0), (SIZE - 5, y0)], fill=BROWN_LIGHT + (255,))
    d.line([(4, y1), (SIZE - 5, y1)], fill=BARK + (255,))
    d.line([(SIZE - 5, y0), (SIZE - 5, y1)], fill=BARK + (255,))
    d.rectangle([5, y0 + 1, SIZE - 6, y1 - 1], fill=BROWN + (255,))
    if top:
        # Small window.
        d.rectangle([6, 6, 9, 9], fill=(150, 190, 210, 255))
        d.rectangle([6, 6, 9, 9], outline=BARK_DARK + (255,))
    else:
        # Handle on the right.
        d.rectangle([11, 3, 12, 5], fill=(210, 190, 90, 255))
    return img


def log_top() -> Image.Image:
    img = base_tile(BROWN_LIGHT, BROWN, BROWN_LIGHT)
    d = ImageDraw.Draw(img)
    for r in (2, 5):
        d.rectangle([r, r, SIZE - 1 - r, SIZE - 1 - r], outline=BROWN_DARK + (255,))
    d.rectangle([0, 0, SIZE - 1, SIZE - 1], outline=BARK + (255,))
    return img


def box_faces(img: Image.Image, u: int, v: int, w: int, h: int, d: int, scale: int = 1, letter: str = "") -> None:
    """Paint one entity-model box (vanilla's box UV layout at texOffs(u, v)) as bevelled brown board faces.

    The four sides run left, front, right, back along the lower strip; top and bottom sit above the
    front. ``letter`` is stamped in the top left corner of the front and back, one image pixel per dot.
    """
    draw = ImageDraw.Draw(img)

    def face(x: int, y: int, fw: int, fh: int, mark: str = "") -> None:
        x0, y0, x1, y1 = x * scale, y * scale, (x + fw) * scale - 1, (y + fh) * scale - 1
        draw.rectangle([x0, y0, x1, y1], fill=BROWN + (255,))
        draw.line([x0, y1, x1, y1], fill=BROWN_DARK + (255,))
        draw.line([x1, y0, x1, y1], fill=BROWN_DARK + (255,))
        draw.line([x0, y0, x1, y0], fill=BROWN_LIGHT + (255,))
        draw.line([x0, y0, x0, y1], fill=BROWN_LIGHT + (255,))
        for row, line in enumerate(DIGITS[mark] if mark else []):
            for col, dot in enumerate(line):
                if dot == "#":
                    img.putpixel((x0 + 1 + col, y0 + 1 + row), INK + (255,))

    face(u + d, v, w, d)
    face(u + d + w, v, w, d)
    face(u, v + d, d, h)
    face(u + d, v + d, w, h, letter)
    face(u + d + w, v + d, d, h)
    face(u + 2 * d + w, v + d, w, h, letter)


def sign_sheet() -> Image.Image:
    """The standing / wall sign's model texture (vanilla's 64x32 layout): board and post."""
    img = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    box_faces(img, 0, 0, 24, 12, 2, letter="S")
    box_faces(img, 0, 14, 2, 14, 2)
    return img


def hanging_sign_sheet() -> Image.Image:
    """The hanging sign's model texture: bracket, chains and board.

    Twice vanilla's resolution, so the S takes half the room and stays clear of the text.
    """
    scale = 2
    img = Image.new("RGBA", (64 * scale, 32 * scale), (0, 0, 0, 0))
    box_faces(img, 0, 0, 16, 2, 4, scale)
    box_faces(img, 0, 12, 14, 10, 2, scale, letter="S")
    draw = ImageDraw.Draw(img)

    def link(x: int, y: int, fill) -> None:
        draw.rectangle([x * scale, y * scale, (x + 1) * scale - 1, (y + 1) * scale - 1], fill=fill + (255,))

    # Two chain strips, 3 wide and 6 tall, that the model crosses into an X on each side.
    for y in range(6):
        for x in ((0, 2) if y in (0, 1, 4) else (1,)):
            link(x, 6 + y, GREY_DARK)
        for x in ((7,) if y in (0, 1, 4) else (6, 8)):
            link(x, 6 + y, GREY_DARK)
    # The attached chains: a 12 x 6 pair running from the top middle to the board's corners.
    for y in range(6):
        for x in (5 - y, 6 + y):
            link(14 + x, 6 + y, GREY_DARK if y % 2 else GREY)
    return img


def hanging_sign_gui() -> Image.Image:
    """The picture behind the text while a hanging sign is being written."""
    img = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)
    draw.rectangle([0, 0, 15, 1], fill=BROWN + (255,))
    draw.line([0, 1, 15, 1], fill=BROWN_DARK + (255,))
    for x in (2, 12):
        draw.rectangle([x, 2, x + 1, 5], fill=GREY_DARK + (255,))
    draw.rectangle([1, 6, 14, 15], fill=BROWN + (255,))
    draw.line([1, 15, 14, 15], fill=BROWN_DARK + (255,))
    draw.line([1, 6, 14, 6], fill=BROWN_LIGHT + (255,))
    return img


def sign_icon(hanging: bool) -> Image.Image:
    """Flat item icon: a small board on a post, or under a bracket on two chains, with a few text marks."""
    img = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)
    if hanging:
        draw.rectangle([1, 1, 14, 2], fill=BROWN + (255,))
        draw.line([1, 2, 14, 2], fill=BROWN_DARK + (255,))
        for x in (4, 11):
            draw.line([x, 3, x, 4], fill=GREY_DARK + (255,))
    else:
        draw.rectangle([7, 11, 8, 14], fill=BROWN_DARK + (255,))
    top = 5 if hanging else 2
    draw.rectangle([2, top, 13, top + 8], fill=BROWN + (255,))
    draw.line([2, top, 13, top], fill=BROWN_LIGHT + (255,))
    draw.line([2, top + 8, 13, top + 8], fill=BROWN_DARK + (255,))
    for y, xs in ((top + 2, (4, 5, 7, 8, 9, 11)), (top + 4, (4, 6, 7, 9, 10)), (top + 6, (5, 6, 7, 9))):
        for x in xs:
            img.putpixel((x, y), INK + (255,))
    return img


def write(img: Image.Image, path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    img.save(path)
    print(f"wrote {path.relative_to(ROOT)}")


def main() -> None:
    for i in range(1, 11):
        write(grey(str(i)), BLOCK_DIR / f"stage_block_{i}.png")
    for i in (1, 2):
        write(grey(f"S{i}"), BLOCK_DIR / f"stage_stairs_{i}.png")
        write(grey(f"L{i}"), BLOCK_DIR / f"stage_slab_{i}.png")
    write(grey("0"), BLOCK_DIR / "stage_fitting.png")  # button + pressure plate face

    write(brown("P"), BLOCK_DIR / "stage_planks.png")
    write(bark("L"), BLOCK_DIR / "stage_log.png")
    write(brown("SL"), BLOCK_DIR / "stage_stripped_log.png")
    write(door(True), BLOCK_DIR / "stage_door_top.png")
    write(door(False), BLOCK_DIR / "stage_door_bottom.png")
    write(green("LV"), BLOCK_DIR / "stage_leaves.png")

    # Stone set: one tile per kind, shared by its stairs / slab / wall.
    for kind, letter in (("cobbled", "C"), ("stone", "S"), ("bricks", "B"), ("polished", "P"),
                         ("cracked", "K"), ("mossy", "M"), ("feature", "F")):
        name = "stage_stone" if kind == "stone" else f"stage_stone_{kind}"
        write(grey(letter), BLOCK_DIR / f"{name}.png")  # stairs / slab / wall
        cube_faces(name, "grey", letter)
        half_side(name, "grey")
        wall_faces(name, "grey", letter)

    # Full cubes get oriented faces (the plain tiles above stay for any shape still using them).
    for i in range(1, 11):
        cube_faces(f"stage_block_{i}", "grey", str(i))
    cube_faces("stage_planks", "brown", "P")
    cube_faces("stage_leaves", "green", "LV")

    # Slabs + stairs: per-half arrows on the sides, labelled T / B tiles on top and bottom.
    for i in (1, 2):
        for shape, letter in (("slab", "L"), ("stairs", "S")):
            half_side(f"stage_{shape}_{i}", "grey")
            top_bottom_faces(f"stage_{shape}_{i}", "grey", f"{letter}{i}")
    half_side("stage_planks", "brown")

    # Logs / wood: arrow along the bark, T / B on the ends.
    cube_faces("stage_wood", "bark", "L")
    cube_faces("stage_stripped_wood", "brown", "SL")
    top_bottom_faces("stage_log_end", "log_end", "")

    # Trapdoor (labelled TD so the T mark reads as "top") and the pressure-plate face.
    write(brown("TD"), BLOCK_DIR / "stage_trapdoor.png")
    top_bottom_faces("stage_trapdoor", "brown", "TD")
    top_bottom_faces("stage_fitting", "grey", "0", bottom=False)  # a pressure plate shows only its top

    # Colour slots: one tile per material x role.
    for role, letter in (("primary", "P"), ("secondary", "S"), ("background", "B")):
        write(clay("T" + letter), BLOCK_DIR / f"stage_terracotta_{role}.png")
        write(pale("C" + letter), BLOCK_DIR / f"stage_concrete_{role}.png")

    write(teal("GT"), BLOCK_DIR / "stage_glazed_terracotta.png")
    for role, letter in (("primary", "P"), ("secondary", "S")):
        write(glass("G" + letter), BLOCK_DIR / f"stage_glass_{role}.png")
        edge = Image.new("RGBA", (SIZE, SIZE), GLASS + (255,))
        write(edge, BLOCK_DIR / f"stage_glass_pane_{role}_top.png")

    # Flat item icon for the door (vanilla doors use item/generated with their own sprite).
    # Item icon: the whole door squeezed into one tile (top half over bottom half).
    icon = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    icon.paste(door(True).resize((10, 8)), (3, 0))
    icon.paste(door(False).resize((10, 8)), (3, 8))
    write(icon, ITEM_DIR / "stage_door.png")

    # Signs: model textures, the hanging sign's edit screen picture and flat item icons.
    write(sign_sheet(), SIGN_DIR / "stage.png")
    write(hanging_sign_sheet(), SIGN_DIR / "hanging" / "stage.png")
    write(hanging_sign_gui(), SIGN_GUI_DIR / "stage.png")
    write(sign_icon(False), ITEM_DIR / "stage_sign.png")
    write(sign_icon(True), ITEM_DIR / "stage_hanging_sign.png")


if __name__ == "__main__":
    main()

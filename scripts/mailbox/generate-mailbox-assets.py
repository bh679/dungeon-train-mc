#!/usr/bin/env python3
"""Generate the mailbox's textures, models and blockstate: three copper finishes.

Each finish (copper, weathered, oxidized) gets six 16x16 textures (front with mail, pressed, empty,
empty pressed, side, top), four orientable models, and a block-state entry for every
facing x lit x triggered. Run from the repo root after changing a palette or the layout:

    python3 scripts/mailbox/generate-mailbox-assets.py

Needs Pillow. The output is committed; nothing runs this in the build. It is deterministic: a second
run changes nothing.

The layout lives in letter grids (front/side/top). The metal letters are shaded the way vanilla
copper is shaded, not filled flat: each letter is a height (outline groove, recess, body, raised
highlight), so raised parts are lit top-left and shadowed bottom-right and recesses the reverse; flat
panels get a diagonal sheen and fine dither on a long shade ramp; and patina grows in from the seams
and from the speck dots. The ramps use vanilla copper's colour values; no vanilla pixels are copied.
"""
import json
import math
import os
import random
from typing import Callable

from PIL import Image

ASSETS = "src/main/resources/assets/dungeontrain"

# Shared colours, drawn flat: slot shadow, book, bulb.
COMMON = {
    "s": "#141414", "w": "#efe6c8", "e": "#c8bea0", "b": "#7a4a28", "B": "#5a331a", "a": "#c9a227",
    "y": "#ffcf6b", "Y": "#4a2a1e", "z": "#fff1b8",
}
# Shade ramps, darkest to lightest.
COPPER = ("#4e281c", "#5f3324", "#713d2b", "#844631", "#904931", "#9a5038", "#a75a40", "#b26247",
          "#c26b4c", "#c87456", "#d67b5b", "#e3826c", "#ee9a80")
PATINA_WEATHERED = ("#24392f", "#2f4a3c", "#3a5a48", "#497164", "#4d7a5c", "#5a8c69", "#64a077",
                    "#66a977", "#70b087", "#7ab799", "#86c2a2", "#94cdb0", "#a6d9bf")
PATINA_OXIDIZED = ("#1b4038", "#24564a", "#2b6152", "#396e59", "#3e816b", "#4c9484", "#53a178",
                   "#4fab90", "#59b292", "#62bc9a", "#6ec59f", "#8fd8c0", "#a9e6d0")
TAN = ("#4f5236", "#6a7147", "#748d57", "#8d8770", "#a0967a")  # where patina meets bare metal
FINISHES = ("copper", "weathered", "oxidized")
SEEDS = {"copper": 100, "weathered": 110, "oxidized": 120}

# Metal letters: outline k, body c, highlight C, recess d, speck v (a patina seed on the body).
METAL = frozenset("kcCdv")
HEIGHT = {"s": -1, "k": 0, "Y": 0, "y": 0, "z": 0, "d": 1, "c": 2, "v": 2, "C": 3}
BRIGHTNESS = {"k": 0.10, "d": 0.28, "c": 0.62, "v": 0.62, "C": 0.92}
BAYER = ((0, 8, 2, 10), (12, 4, 14, 6), (3, 11, 1, 9), (15, 7, 13, 5))
BEVEL, SHEEN, DITHER, JITTER = 0.13, 0.09, 0.05, 0.02

FACING_Y = {"north": 0, "east": 90, "south": 180, "west": 270}


def grid(fill):
    return [[fill] * 16 for _ in range(16)]


def rect(g, x0, y0, x1, y1, ch):
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            g[y][x] = ch


def border(g, ch):
    for i in range(16):
        g[0][i] = g[15][i] = g[i][0] = g[i][15] = ch


def front(has_mail, pressed):
    """A book-sized slot (a book shows while it holds mail; a flap in the body colour shuts it when
    empty), a copper-bulb lamp bottom left and the button bottom right."""
    g = grid("c")
    border(g, "k")
    rect(g, 1, 1, 14, 1, "C")
    g[13][2] = g[13][12] = g[10][13] = "v"
    rect(g, 2, 2, 13, 8, "d")
    rect(g, 3, 3, 12, 7, "s")
    if has_mail:
        rect(g, 4, 4, 11, 4, "b")
        rect(g, 4, 5, 11, 5, "w")
        g[5][11] = "e"
        rect(g, 4, 6, 11, 6, "B")
        g[4][4] = g[6][4] = "a"
    else:
        rect(g, 3, 3, 12, 7, "c")
        rect(g, 3, 3, 12, 3, "C")
        rect(g, 7, 6, 8, 6, "d")
    rect(g, 3, 9, 6, 12, "k")
    rect(g, 4, 10, 5, 11, "y" if has_mail else "Y")
    if has_mail:
        g[10][4] = "z"
    rect(g, 9, 10, 11, 12, "d" if pressed else "C")
    g[11][10] = "k" if pressed else "d"
    return g


def side():
    g = grid("c")
    border(g, "k")
    rect(g, 1, 5, 14, 5, "C")
    rect(g, 1, 10, 14, 10, "C")
    for x, y in ((3, 3), (11, 7), (6, 12)):
        g[y][x] = "v"
    return g


def top():
    g = grid("d")
    border(g, "k")
    rect(g, 3, 3, 12, 12, "c")
    return g


def smooth_noise(seed: int, cell: float) -> Callable[[int, int], float]:
    """Value noise in [0, 1] with smoothstep blending, fixed by its seed."""
    rng = random.Random(seed)
    lattice = {(i, j): rng.random() for i in range(-1, 10) for j in range(-1, 10)}

    def sample(x: int, y: int) -> float:
        gx, gy = x / cell, y / cell
        i, j = math.floor(gx), math.floor(gy)
        tx, ty = gx - i, gy - j
        tx, ty = tx * tx * (3 - 2 * tx), ty * ty * (3 - 2 * ty)
        upper = lattice[(i, j)] + (lattice[(i + 1, j)] - lattice[(i, j)]) * tx
        lower = lattice[(i, j + 1)] + (lattice[(i + 1, j + 1)] - lattice[(i, j + 1)]) * tx
        return upper + (lower - upper) * ty

    return sample


def height(g, x: int, y: int) -> int:
    if not (0 <= x < 16 and 0 <= y < 16):
        return 0  # past the block edge reads as the outline groove
    return HEIGHT.get(g[y][x], 0)


def sign(v: int) -> int:
    return (v > 0) - (v < 0)


def pick(ramp: tuple, brightness: float) -> str:
    return ramp[max(0, min(len(ramp) - 1, int(brightness * len(ramp))))]


def brightness_at(g, x: int, y: int, sheen_noise, rng: random.Random) -> float:
    """Role brightness, bevel from the neighbours' heights, diagonal sheen and dither."""
    ch = g[y][x]
    h = HEIGHT[ch]
    bevel = BEVEL * (sign(h - height(g, x, y - 1)) + sign(h - height(g, x - 1, y))
                     - sign(h - height(g, x, y + 1)) - sign(h - height(g, x + 1, y)))
    # Vanilla's sheen bands run top-right to bottom-left; the outline groove barely catches it.
    amplitude = SHEEN if ch != "k" else SHEEN / 3
    sheen = amplitude * math.sin((x + y) * 0.62 + sheen_noise(x, y) * 4.0)
    dither = (BAYER[y % 4][x % 4] / 16 - 0.5) * DITHER
    return BRIGHTNESS[ch] + bevel + sheen + dither + (rng.random() - 0.5) * JITTER


def patina_at(g, x: int, y: int, patina_noise, seeds, rng: random.Random) -> tuple[float, int]:
    """How far patina has crept over this pixel, and its distance to the nearest speck seed."""
    h = HEIGHT[g[y][x]]
    seam = any(height(g, x + dx, y + dy) < h for dx in (-1, 0, 1) for dy in (-1, 0, 1))
    near = min((abs(x - sx) + abs(y - sy) for sx, sy in seeds), default=9)
    amount = (0.55 * patina_noise(x, y) + (0.22 if seam else 0.0)
              + max(0.0, 0.35 - 0.12 * near) + 0.08 * rng.random())
    return amount, near


def metal_colour(finish: str, ch: str, b: float, patina: float, near: int, rng: random.Random) -> str:
    if finish == "copper":
        if near == 0:
            return pick(PATINA_OXIDIZED, 0.45)  # a verdigris dot
        if near == 1 and ch != "k" and rng.random() < 0.5:
            return pick(TAN, b * 0.9)  # its brown ring
        return pick(COPPER, b)
    if finish == "weathered":
        if patina > 0.3 or ch == "k":  # the outline groove stays a clean dark green
            return pick(PATINA_WEATHERED, b)
        return pick(TAN, b * 0.9) if patina > 0.12 else pick(COPPER, b)
    if near == 0:
        return pick(PATINA_OXIDIZED, 0.95)  # bright verdigris bloom
    if patina < 0.1 and ch in "cC":
        return pick(TAN, b * 0.9)  # a last fleck of old metal
    return pick(PATINA_OXIDIZED, b)


def shade(g, finish: str, seed: int):
    """Colour every metal pixel of a design grid; other letters stay None (drawn from COMMON)."""
    sheen_noise = smooth_noise(seed, 5)
    patina_noise = smooth_noise(seed + 1, 3)
    rng = random.Random(seed + 2)
    seeds = [(x, y) for y in range(16) for x in range(16) if g[y][x] == "v"]
    out = [[None] * 16 for _ in range(16)]
    for y in range(16):
        for x in range(16):
            ch = g[y][x]
            if ch not in METAL:
                continue
            b = brightness_at(g, x, y, sheen_noise, rng)
            patina, near = patina_at(g, x, y, patina_noise, seeds, rng)
            out[y][x] = metal_colour(finish, ch, b, patina, near, rng)
    return out


def save(g, finish: str, seed: int, path: str) -> None:
    metal = shade(g, finish, seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            h = metal[y][x] or COMMON[g[y][x]]
            im.putpixel((x, y), (int(h[1:3], 16), int(h[3:5], 16), int(h[5:7], 16), 255))
    im.save(path)


def model_name(finish, lit, triggered):
    return f"mailbox_{finish}" + ("" if lit else "_empty") + ("_pressed" if triggered else "")


def main():
    tex_dir = f"{ASSETS}/textures/block"
    model_dir = f"{ASSETS}/models/block"
    os.makedirs(tex_dir, exist_ok=True)
    os.makedirs(model_dir, exist_ok=True)
    variants = {}
    for finish in FINISHES:
        seed = SEEDS[finish]
        save(side(), finish, seed + 3, f"{tex_dir}/mailbox_{finish}_side.png")
        save(top(), finish, seed + 5, f"{tex_dir}/mailbox_{finish}_top.png")
        for lit in (True, False):
            for triggered in (False, True):
                name = model_name(finish, lit, triggered)
                tex = f"mailbox_{finish}_front" + ("" if lit else "_empty") + ("_pressed" if triggered else "")
                # One seed for every front of a finish, so pressing or emptying it never reshuffles the metal.
                save(front(lit, triggered), finish, seed, f"{tex_dir}/{tex}.png")
                model = {
                    "parent": "minecraft:block/orientable",
                    "textures": {
                        "front": f"dungeontrain:block/{tex}",
                        "side": f"dungeontrain:block/mailbox_{finish}_side",
                        "top": f"dungeontrain:block/mailbox_{finish}_top",
                    },
                }
                with open(f"{model_dir}/{name}.json", "w") as f:
                    json.dump(model, f, indent=2)
                    f.write("\n")
                for facing, y in FACING_Y.items():
                    key = f"facing={facing},finish={finish},lit={str(lit).lower()},triggered={str(triggered).lower()}"
                    entry = {"model": f"dungeontrain:block/{name}"}
                    if y:
                        entry["y"] = y
                    variants[key] = entry
    with open(f"{ASSETS}/blockstates/mailbox.json", "w") as f:
        json.dump({"variants": variants}, f, indent=2)
        f.write("\n")
    print(f"{len(variants)} block states, {len(FINISHES) * 4} models, {len(FINISHES) * 6} textures")


if __name__ == "__main__":
    main()

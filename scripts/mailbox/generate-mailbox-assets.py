#!/usr/bin/env python3
"""Generate the mailbox's textures, models and blockstate: three copper finishes.

Each finish (copper, weathered, oxidized) gets six 16x16 textures (front with mail, pressed, empty,
empty pressed, side, top), four orientable models, and a block-state entry for every
facing x lit x triggered. Run from the repo root after changing a palette or the layout:

    python3 scripts/mailbox/generate-mailbox-assets.py

Needs Pillow. The output is committed; nothing runs this in the build.
"""
import json
import os

from PIL import Image

ASSETS = "src/main/resources/assets/dungeontrain"

# Shared colours: slot shadow, book, bulb.
COMMON = {
    "s": "#141414", "w": "#efe6c8", "e": "#c8bea0", "b": "#7a4a28", "B": "#5a331a", "a": "#c9a227",
    "y": "#ffcf6b", "Y": "#4a2a1e", "z": "#fff1b8",
}
# Per finish: outline k, body c, highlight C, dark d, speck v.
FINISHES = {
    "copper": {"k": "#6b3d2c", "c": "#c06c4a", "C": "#e0896a", "d": "#8a4b36", "v": "#5fa88a"},
    "weathered": {"k": "#2f4a3c", "c": "#6a9a73", "C": "#86b48c", "d": "#4d7a5c", "v": "#c06c4a"},
    "oxidized": {"k": "#24564a", "c": "#4fa58c", "C": "#6cc2a6", "d": "#3a7f6c", "v": "#8fd8c0"},
}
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


def save(g, palette, path):
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            h = palette[g[y][x]]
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
    for finish, colours in FINISHES.items():
        palette = {**COMMON, **colours}
        save(side(), palette, f"{tex_dir}/mailbox_{finish}_side.png")
        save(top(), palette, f"{tex_dir}/mailbox_{finish}_top.png")
        for lit in (True, False):
            for triggered in (False, True):
                name = model_name(finish, lit, triggered)
                tex = f"mailbox_{finish}_front" + ("" if lit else "_empty") + ("_pressed" if triggered else "")
                save(front(lit, triggered), palette, f"{tex_dir}/{tex}.png")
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

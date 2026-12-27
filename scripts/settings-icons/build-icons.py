#!/usr/bin/env python3
"""Draws the Options screen's tab icons, 8x8 each, for assets/dungeontrain/font/settings_icons.json
(U+E000 magnifying glass). Re-run after an edit and commit the PNG. Needs Pillow.
"""
from pathlib import Path

from PIL import Image

OUT = Path(__file__).resolve().parents[2] / "src/main/resources/assets/dungeontrain/textures/font/settings_icons.png"

GLASS = [
    "..WWW...",
    ".W...W..",
    "W.....W.",
    "W.....W.",
    "W.....W.",
    ".W...W..",
    "..WWWWW.",
    "......WW",
]

image = Image.new("RGBA", (8, 8), (0, 0, 0, 0))
for y, row in enumerate(GLASS):
    for x, cell in enumerate(row):
        if cell == "W":
            image.putpixel((x, y), (255, 255, 255, 255))
image.save(OUT)
print(OUT)

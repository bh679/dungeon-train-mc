#!/usr/bin/env python3
"""Render the pause menu's social icon sprites (textures/gui/social/<id>.png).

The marks are the Simple Icons (CC0) SVGs on the dungeon.training homepage footer, read from a
dp-relay checkout. macOS only: qlmanage draws each SVG white-on-black at 256 px, and the black
becomes transparency. Output is 24x24, which GUI scales 2 and 4 draw pixel for pixel.

    python3 scripts/social-icons/render.py ~/Projects/dp-relay
"""
import pathlib
import re
import subprocess
import sys
import tempfile

from PIL import Image

IDS = ["youtube", "tiktok", "instagram", "x", "facebook", "threads", "bluesky", "twitch", "kick"]
SIZE = 24
OUT = pathlib.Path(__file__).resolve().parents[2] / "src/main/resources/assets/dungeontrain/textures/gui/social"


def footer_svgs(relay: pathlib.Path) -> dict:
    html = (relay / "public/dungeontrain/index.html").read_text(encoding="utf-8")
    found = {}
    for m in re.finditer(r'aria-label="([^"]+)"[^>]*>(<svg.*?</svg>)', html):
        found.setdefault(m.group(1).lower(), m.group(2))
    missing = [i for i in IDS if i not in found]
    if missing:
        sys.exit(f"footer has no SVG for: {', '.join(missing)}")
    return found


def render(svg: str, work: pathlib.Path, name: str) -> Image.Image:
    styled = svg.replace("<svg ", '<svg xmlns="http://www.w3.org/2000/svg" width="512" height="512" '
                                  'fill="#ffffff" style="background:#000" ', 1)
    src = work / f"{name}.svg"
    src.write_text(styled, encoding="utf-8")
    subprocess.run(["qlmanage", "-t", "-s", "256", "-o", str(work), str(src)],
                   check=True, capture_output=True)
    return Image.open(work / f"{name}.svg.png").convert("L")


def main() -> None:
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    svgs = footer_svgs(pathlib.Path(sys.argv[1]).expanduser())
    OUT.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        for name in IDS:
            alpha = render(svgs[name], pathlib.Path(tmp), name).resize((SIZE, SIZE), Image.LANCZOS)
            sprite = Image.new("RGBA", (SIZE, SIZE), (255, 255, 255, 0))
            sprite.putalpha(alpha)
            sprite.save(OUT / f"{name}.png", optimize=True)
            print(f"wrote {name}.png")


if __name__ == "__main__":
    main()

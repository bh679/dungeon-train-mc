#!/usr/bin/env python3
"""Generate the Track Stage placeholder assets (``trackstage_*``) from the Stage ones (``stage_*``).

The Track Stage blocks are the Stage blocks' catalogue under a second prefix (see
``block/stage/TrackStagePlaceholderBlocks``), so their assets are the committed Stage assets copied
across: every ``stage_*`` blockstate and block/item model with its ``dungeontrain:block/stage_`` /
``dungeontrain:item/stage_`` references renamed, and every ``stage_*`` texture with an amber rail
stripe across rows 12-13 so a Track Stage block never reads as a Stage one. Re-run after changing
any Stage asset:

    python3 scripts/assets/gen-trackstage-placeholder-assets.py          # write
    python3 scripts/assets/gen-trackstage-placeholder-assets.py --check  # fail if out of date
"""
from __future__ import annotations

import argparse
import io
import sys
from pathlib import Path

try:
    from PIL import Image
except ImportError:  # pragma: no cover
    sys.exit("Pillow is required: pip install pillow")

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "src/main/resources/assets/dungeontrain"
JSON_DIRS = ("blockstates", "models/block", "models/item")
TEXTURE_DIRS = ("textures/block", "textures/item")

SOURCE = "stage_"
TARGET = "trackstage_"
SIZE = 16
RAIL = (224, 160, 32)
RAIL_DARK = (120, 80, 20)


def rename_refs(text: str) -> str:
    """Point a copied JSON's own asset references at the Track Stage twins."""
    for kind in ("block", "item"):
        text = text.replace(f'"dungeontrain:{kind}/{SOURCE}', f'"dungeontrain:{kind}/{TARGET}')
    return text


def rail_stripe(img: Image.Image) -> Image.Image:
    """Amber rail across rows 12-13 with dark sleepers every 4px; each pixel keeps its alpha."""
    out = img.convert("RGBA")
    px = out.load()
    width, height = out.size
    # Animated / larger textures: stripe every 16x16 frame the same way.
    for top in range(0, height, SIZE):
        for dy in (12, 13):
            y = top + dy
            if y >= height:
                continue
            for x in range(1, min(width, SIZE) - 1):
                alpha = px[x, y][3]
                if alpha == 0:
                    continue
                colour = RAIL_DARK if (x % 4 == 1 and dy == 13) else RAIL
                px[x, y] = colour + (alpha,)
    return out


def png_bytes(img: Image.Image) -> bytes:
    buf = io.BytesIO()
    img.save(buf, format="PNG")
    return buf.getvalue()


def planned() -> dict[Path, bytes]:
    """Every Track Stage asset path and the bytes it should hold."""
    out: dict[Path, bytes] = {}
    for sub in JSON_DIRS:
        for src in sorted((ASSETS / sub).glob(f"{SOURCE}*.json")):
            dst = src.with_name(TARGET + src.name[len(SOURCE):])
            out[dst] = rename_refs(src.read_text(encoding="utf-8")).encode("utf-8")
    for sub in TEXTURE_DIRS:
        for src in sorted((ASSETS / sub).glob(f"{SOURCE}*.png")):
            dst = src.with_name(TARGET + src.name[len(SOURCE):])
            with Image.open(src) as img:
                out[dst] = png_bytes(rail_stripe(img))
    return out


def main() -> int:
    parser = argparse.ArgumentParser(description="Generate trackstage_* assets from stage_* ones.")
    parser.add_argument("--check", action="store_true", help="fail when a generated asset is stale")
    args = parser.parse_args()

    files = planned()
    stale = [p for p, data in files.items() if not p.exists() or p.read_bytes() != data]
    if args.check:
        for p in stale:
            print(f"stale: {p.relative_to(ROOT)}", file=sys.stderr)
        if stale:
            print("Run: python3 scripts/assets/gen-trackstage-placeholder-assets.py", file=sys.stderr)
            return 1
        print(f"{len(files)} Track Stage assets up to date.")
        return 0
    for p in stale:
        p.write_bytes(files[p])
    print(f"Wrote {len(stale)} of {len(files)} Track Stage assets.")
    return 0


if __name__ == "__main__":
    sys.exit(main())

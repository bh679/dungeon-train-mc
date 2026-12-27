#!/usr/bin/env python3
"""Generate the ArchiveBot's entity textures from the approved pixel design.

Writes, under src/main/resources/assets/dungeontrain/textures/entity/archive_bot/:
  archive_bot.png       64x64 skin; box UVs match ArchiveBotModel#createBodyLayer
  archive_bot_glow.png  64x64 full-bright overlay (lamp shade, chin LED), rest transparent
  archive_bot_face.png  face atlas: one row of 7x4 frames per face, in faces.json order
  archive_bot_hats.png  hat atlas; box UVs are packed here and written back into
                        assets/dungeontrain/archive_bot/hats.json (ArchiveBotHatModel reads them)

Usage: python3 scripts/archivebot/build-textures.py [--check]
--check fails (exit 1) if the committed PNGs or hats.json UVs differ from what this script would write.
"""
import io
import json
import math
import sys
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "src/main/resources/assets/dungeontrain/textures/entity/archive_bot"
FACES = Path(__file__).with_name("faces.json")
HATS = ROOT / "src/main/resources/assets/dungeontrain/archive_bot/hats.json"
HAT_TEX = 128

FACE_W, FACE_H = 7, 4


def hexc(h, a=255):
    h = h.lstrip("#")
    return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), a)


B, BS, BD, BDD = hexc("d9cfb4"), hexc("bfb396"), hexc("9c9077"), hexc("857a63")
SCR, SCR_HI = hexc("16211b"), hexc("2a3a30")
M, MD, DK = hexc("5f666b"), hexc("454b50"), hexc("33383c")
CU, CU_HI = hexc("c56b3a"), hexc("e0925f")
WOOD, WOODD, WOODK = hexc("8a5d3b"), hexc("7a5233"), hexc("5b3c24")
SLOT, LED, LAMP = hexc("3a352c"), hexc("7dffa0"), hexc("ffd36b")
GLOW, GLOW_DIM = hexc("7dffa0"), hexc("2f7a48")
SPINES = ["b8433a", "3a6fb8", "d4a23b", "4a8a4a", "8a3ab8", "c56b3a"]


class Box:
    """A cube's UV footprint, laid out the way vanilla ModelPart.Cube maps it."""

    def __init__(self, u, v, w, h, d):
        self.u, self.v, self.w, self.h, self.d = u, v, w, h, d

    def faces(self):
        u, v, w, h, d = self.u, self.v, self.w, self.h, self.d
        return {
            "top": (u + d, v, w, d),
            "bottom": (u + d + w, v, w, d),
            "right": (u, v + d, d, h),
            "front": (u + d, v + d, w, h),
            "left": (u + d + w, v + d, d, h),
            "back": (u + d + w + d, v + d, w, h),
        }


# Must match ArchiveBotModel#createBodyLayer (texOffs and integer box sizes).
BOXES = {
    "head_core": Box(0, 0, 8, 7, 5),
    "head_main": Box(0, 12, 9, 6, 5),
    "glass": Box(30, 0, 7, 4, 1),
    "crown": Box(30, 6, 7, 1, 3),
    "step1": Box(30, 12, 8, 6, 1),
    "step2": Box(48, 0, 7, 4, 1),
    "step3": Box(48, 6, 5, 2, 1),
    "body": Box(0, 24, 6, 4, 4),
    "satchel": Box(20, 24, 6, 3, 2),
    "arm_r": Box(36, 24, 2, 4, 2),
    "arm_l": Box(44, 24, 2, 4, 2),
    "leg_r": Box(0, 34, 2, 3, 2),
    "leg_l": Box(8, 34, 2, 3, 2),
    "stalk": Box(52, 24, 1, 2, 1),
    "shade": Box(52, 28, 3, 1, 2),
}


def fill(img, rect, color):
    x, y, w, h = rect
    for i in range(x, x + w):
        for j in range(y, y + h):
            img.putpixel((i, j), color)


def px(img, face_rect, cx, cy, color):
    x, y, _, _ = face_rect
    img.putpixel((x + cx, y + cy), color)


def paint_box(img, name, top, side, front=None, back=None, bottom=None):
    f = BOXES[name].faces()
    fill(img, f["top"], top)
    fill(img, f["bottom"], bottom or side)
    fill(img, f["right"], side)
    fill(img, f["left"], side)
    fill(img, f["front"], front or side)
    fill(img, f["back"], back or side)
    return f


def build_skin():
    img = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
    glow = Image.new("RGBA", (64, 64), (0, 0, 0, 0))

    paint_box(img, "head_core", B, BS, front=B, back=BD, bottom=BS)
    f = paint_box(img, "head_main", B, BS, front=B, back=BD, bottom=BS)
    # bezel around the glass, chin with floppy slot and LED
    for cx in range(1, 8):
        for cy in range(0, 5):
            px(img, f["front"], cx, cy, BD)
    for cx in range(9):
        px(img, f["front"], cx, 5, BS)
    for cx in (4, 5, 6):
        px(img, f["front"], cx, 5, SLOT)
    px(img, f["front"], 1, 5, LED)
    px(glow, f["front"], 1, 5, LED)
    # side vents
    for side in ("left", "right"):
        for cx in (1, 2, 3):
            for cy in (2, 3):
                px(img, f[side], cx, cy, BDD)

    g = paint_box(img, "glass", SCR, SCR, front=SCR)
    px(img, g["front"], 0, 0, SCR_HI)
    px(img, g["front"], 1, 0, SCR_HI)

    paint_box(img, "crown", B, BS, front=BS, back=BD)
    paint_box(img, "step1", BS, BD, front=BD, back=BD)
    paint_box(img, "step2", BD, BD, front=BD, back=BDD)
    s3 = paint_box(img, "step3", BD, BDD, front=BDD, back=BDD)
    for cx in (1, 2, 3):
        px(img, s3["back"], cx, 0, hexc("6f6552"))

    b = paint_box(img, "body", WOOD, WOOD, front=WOOD, back=WOOD, bottom=WOODD)
    for cx in (1, 2, 3, 4):
        for cy in (1, 2):
            px(img, b["front"], cx, cy, CU)
    px(img, b["front"], 2, 1, CU_HI)
    px(img, b["front"], 3, 1, CU_HI)
    for cy in (0, 1, 2):  # satchel straps over the shoulders
        px(img, b["front"], 0, cy, WOODK)
        px(img, b["front"], 5, cy, WOODK)

    s = paint_box(img, "satchel", WOODD, WOODD, front=WOODD, back=WOODK)
    for cx, col in enumerate(SPINES):
        for cy in (1, 2) if cx % 3 != 1 else (2,):
            px(img, s["back"], cx, cy, hexc(col))
    for side in ("left", "right"):
        for cy in (1, 2):
            px(img, s[side], 0, cy, hexc(SPINES[0]))

    for arm in ("arm_r", "arm_l"):
        a = paint_box(img, arm, M, M, bottom=MD)
        for face in ("front", "back", "left", "right"):
            x, y, w, h = a[face]
            fill(img, (x, y + h - 1, w, 1), MD)
    for leg in ("leg_r", "leg_l"):
        l = paint_box(img, leg, MD, MD, bottom=DK)
        for face in ("front", "back", "left", "right"):
            x, y, w, h = l[face]
            fill(img, (x, y + h - 1, w, 1), DK)

    paint_box(img, "stalk", DK, DK)
    sh = paint_box(img, "shade", LAMP, LAMP)
    for rect in sh.values():
        fill(glow, rect, LAMP)
    return img, glow


def build_faces():
    faces = json.loads(FACES.read_text())["faces"]
    cols = max(len(f["frames"]) for f in faces)
    w, h = cols * FACE_W, len(faces) * FACE_H
    W, H = 1 << (w - 1).bit_length(), 1 << (h - 1).bit_length()
    img = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    for row, face in enumerate(faces):
        for col, frame in enumerate(face["frames"]):
            rows = frame["rows"]
            assert len(rows) == FACE_H and all(len(r) == FACE_W for r in rows), face["id"]
            for y, line in enumerate(rows):
                for x, ch in enumerate(line):
                    color = {"#": GLOW, "=": GLOW_DIM}.get(ch)
                    if color:
                        img.putpixel((col * FACE_W + x, row * FACE_H + y), color)
    return img


# ---- hats --------------------------------------------------------------------------------------
# A hat box keeps its exact size in the model, but its UVs use whole-texel sizes (ArchiveBotHatModel
# grows or shrinks the cube to the exact size with a CubeDeformation), so every face is whole texels.

def texel_dims(box):
    x0, y0, z0, x1, y1, z1 = box
    # Half rounds up, as Java's Math.round does in ArchiveBotHatModel (Python's round() would go to even).
    return tuple(max(1, math.floor(v + 0.5)) for v in (x1 - x0, y1 - y0, z1 - z0))


def shade(color, k):
    r, g, b, a = color
    return (int(r * k), int(g * k), int(b * k), a)


def face_px(img, rect, cx, cy, color):
    x, y, w, h = rect
    if 0 <= cx < w and 0 <= cy < h:
        img.putpixel((x + cx, y + cy), color)


def face_fill(img, rect, cx, cy, cw, ch, color):
    for i in range(cx, cx + cw):
        for j in range(cy, cy + ch):
            face_px(img, rect, i, j, color)


SIDES = ("front", "back", "left", "right")
QUARTERS = [hexc("e04a3a"), hexc("ffd84a"), hexc("3a6fb8"), hexc("4a8a4a")]
GEMS = {"front": hexc("d23a3a"), "back": hexc("3a6fd2"), "left": hexc("3ab85a"), "right": hexc("d23a3a")}


def paint_pattern(img, pattern, face, rect, base):
    _, _, w, h = rect
    side = face in SIDES
    if pattern == "dots":
        for x in range(0, w, 3):
            face_px(img, rect, x, (x // 3) % 2, hexc("fff3a0"))
    elif pattern == "fluff":
        face_px(img, rect, 0, 0, hexc("ffffff"))
        face_px(img, rect, w - 1, h - 1, hexc("ffffff"))
    elif pattern == "stars" and side:
        if face in ("front", "back"):
            face_px(img, rect, w // 2, 0, hexc("ffd84a"))
        elif h > 1:
            face_px(img, rect, 0, h - 1, hexc("ffd84a"))
    elif pattern == "brim" and face == "top":
        face_fill(img, rect, 0, 0, w, 1, hexc("8e5f31"))
        face_fill(img, rect, 0, h - 1, w, 1, hexc("8e5f31"))
    elif pattern == "cowband" and side:
        face_fill(img, rect, 0, h - 2, w, 1, hexc("4a2e1a"))
        if face == "front":
            face_px(img, rect, w // 2, h - 2, hexc("e0b84a"))
    elif pattern == "band" and face != "top":
        face_fill(img, rect, 0, h - 1, w, 1, hexc("d4cfc4"))
    elif pattern == "pleat":
        if face == "top":
            face_fill(img, rect, 1, 1, w - 2, h - 2, hexc("dedad2"))
            face_fill(img, rect, 2, 2, w - 4, h - 4, hexc("ffffff"))
        else:
            for x in range(1, w, 2):
                face_fill(img, rect, x, 1, 1, h - 1, hexc("dedad2"))
    elif pattern == "sheen" and face in ("front", "left"):
        face_fill(img, rect, 0, 0, 1, h, hexc("4a4e58"))
    elif pattern == "quarters":
        if face == "top":
            hw, hh = w // 2, h // 2
            face_fill(img, rect, 0, 0, hw, hh, QUARTERS[0])
            face_fill(img, rect, hw, 0, w - hw, hh, QUARTERS[1])
            face_fill(img, rect, hw, hh, w - hw, h - hh, QUARTERS[2])
            face_fill(img, rect, 0, hh, hw, h - hh, QUARTERS[3])
        elif side:
            i = {"front": 0, "left": 1, "back": 2, "right": 3}[face]
            face_fill(img, rect, 0, 0, w // 2, h, QUARTERS[i])
            face_fill(img, rect, w // 2, 0, w - w // 2, h, QUARTERS[(i + 1) % 4])
    elif pattern == "blade":
        face_fill(img, rect, 0, 0, 1, h, hexc("e04a3a"))
        face_fill(img, rect, w - 1, 0, 1, h, hexc("e04a3a"))
    elif pattern in ("knit", "knitw") and side:
        dark = shade(base, 0.82 if pattern == "knit" else 0.88)
        for x in range(1, w, 2):
            face_fill(img, rect, x, 0, 1, h, dark)
    elif pattern == "gems" and side:
        face_px(img, rect, w // 2, 0, GEMS[face])
    elif pattern == "tipgem" and face == "top":
        face_px(img, rect, 0, 0, hexc("ffffff"))


def pack_hat_uvs(hats):
    """Shelf-pack every hat box's UV footprint into the HAT_TEX square, tallest first. Deterministic."""
    boxes = [b for hat in hats["hats"].values() for b in hat["boxes"]]
    def footprint(b):
        w, h, d = texel_dims(b["box"])
        return 2 * (d + w), d + h
    order = sorted(range(len(boxes)), key=lambda i: (-footprint(boxes[i])[1], -footprint(boxes[i])[0], i))
    x = y = shelf = 0
    for i in order:
        fw, fh = footprint(boxes[i])
        if x + fw > HAT_TEX:
            x, y, shelf = 0, y + shelf, 0
        assert y + fh <= HAT_TEX, "hat UVs overflow the atlas"
        boxes[i]["uv"] = [x, y]
        x, shelf = x + fw, max(shelf, fh)


def build_hats():
    hats = json.loads(HATS.read_text())
    pack_hat_uvs(hats)
    img = Image.new("RGBA", (HAT_TEX, HAT_TEX), (0, 0, 0, 0))
    for hat in hats["hats"].values():
        for b in hat["boxes"]:
            w, h, d = texel_dims(b["box"])
            faces = Box(b["uv"][0], b["uv"][1], w, h, d).faces()
            base = hexc(b["color"])
            for name, rect in faces.items():
                fill(img, rect, base)
                paint_pattern(img, b.get("pattern"), name, rect, base)
    return img, hats_json_text(hats)


def hats_json_text(hats):
    """hats.json with one box per line, so geometry edits read as small diffs."""
    lines = ["{", f'  "pivot": {json.dumps(hats["pivot"])},', f'  "tilt": {json.dumps(hats["tilt"])},', '  "hats": {']
    names = list(hats["hats"])
    for n, name in enumerate(names):
        hat = hats["hats"][name]
        lines.append(f'    "{name}": {{"full": {json.dumps(hat["full"])}, "boxes": [')
        for i, b in enumerate(hat["boxes"]):
            sep = "," if i < len(hat["boxes"]) - 1 else ""
            lines.append("      " + json.dumps(b, separators=(", ", ": ")) + sep)
        lines.append("    ]}" + ("," if n < len(names) - 1 else ""))
    lines += ["  }", "}", ""]
    return "\n".join(lines)


def png_bytes(img):
    buf = io.BytesIO()
    img.save(buf, "PNG", optimize=True)
    return buf.getvalue()


def main():
    check = "--check" in sys.argv
    skin, glow = build_skin()
    hats_img, hats_json = build_hats()
    outputs = {
        "archive_bot.png": png_bytes(skin),
        "archive_bot_glow.png": png_bytes(glow),
        "archive_bot_face.png": png_bytes(build_faces()),
        "archive_bot_hats.png": png_bytes(hats_img),
    }
    stale = []
    OUT.mkdir(parents=True, exist_ok=True)
    for name, data in outputs.items():
        path = OUT / name
        if check:
            if not path.exists() or Image.open(path).tobytes() != Image.open(io.BytesIO(data)).tobytes():
                stale.append(name)
        else:
            path.write_bytes(data)
            print(f"wrote {path.relative_to(ROOT)}")
    if check:
        if HATS.read_text() != hats_json:
            stale.append(str(HATS.relative_to(ROOT)))
    else:
        HATS.write_text(hats_json)
        print(f"wrote {HATS.relative_to(ROOT)}")
    if stale:
        print("stale: " + ", ".join(stale) + " (run scripts/archivebot/build-textures.py)")
        sys.exit(1)


if __name__ == "__main__":
    main()

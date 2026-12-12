#!/usr/bin/env python3
"""Generate the ArchiveBot's entity textures from the approved pixel design.

Writes, under src/main/resources/assets/dungeontrain/textures/entity/archive_bot/:
  archive_bot.png       64x64 skin; box UVs match ArchiveBotModel#createBodyLayer
  archive_bot_glow.png  64x64 full-bright overlay (lamp shade, chin LED), rest transparent
  archive_bot_face.png  face atlas: one row of 7x4 frames per face, in faces.json order

Usage: python3 scripts/archivebot/build-textures.py [--check]
--check fails (exit 1) if the committed PNGs differ from what this script would write.
"""
import io
import json
import sys
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "src/main/resources/assets/dungeontrain/textures/entity/archive_bot"
FACES = Path(__file__).with_name("faces.json")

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


def png_bytes(img):
    buf = io.BytesIO()
    img.save(buf, "PNG", optimize=True)
    return buf.getvalue()


def main():
    check = "--check" in sys.argv
    skin, glow = build_skin()
    outputs = {
        "archive_bot.png": png_bytes(skin),
        "archive_bot_glow.png": png_bytes(glow),
        "archive_bot_face.png": png_bytes(build_faces()),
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
    if stale:
        print("stale: " + ", ".join(stale) + " (run scripts/archivebot/build-textures.py)")
        sys.exit(1)


if __name__ == "__main__":
    main()

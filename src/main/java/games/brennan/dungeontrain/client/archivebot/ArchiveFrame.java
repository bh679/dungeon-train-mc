package games.brennan.dungeontrain.client.archivebot;

/**
 * The bot's own head, drawn as the frame: the model's front is 9 by 7 pixels with notched corners
 * (an 8 by 7 core over a 9 by 6 shell) and a 7 by 4 screen one pixel in from the top and sides, a
 * name plate, the book slot and a power light on the 2-pixel chin. Kept at those proportions whatever
 * the window's shape; the case is drawn in chunky pixels, the screen inside at full resolution.
 * Nothing is painted around the head: the screen's background (the dimmed world) shows there.
 */
final class ArchiveFrame {

    static final int CASE = 0xFFBFB396;
    static final int CASE_LIGHT = 0xFFD9CFB4;
    static final int CASE_DARK = 0xFF9C9077;
    static final int GLASS_EDGE = 0xFF33383C;
    static final int SLOT = 0xFF2B2620;
    static final int PLATE = 0xFFD9CFB4;
    static final int PLATE_EDGE = 0xFF857A63;
    static final int PLATE_INK = 0xFF3A352A;
    static final int GLINT = 0xFFFFF2CC;
    static final int LED = 0xFF5BD35B;
    private static final int SCANLINE = 0x38000000;

    /** Head front in model pixels. */
    static final int HEAD_W = 9;
    static final int HEAD_H = 7;
    /** Steps cut off each screen corner, in chunky pixels. */
    static final int GLASS_CUT = 2;

    /** The screen, where programs draw, and the head around it (clicks outside it close). */
    record Glass(int x, int y, int w, int h, int hx, int hy, int hw, int hh, int px) {
        boolean inHead(double mx, double my) {
            return mx >= hx && mx < hx + hw && my >= hy && my < hy + hh;
        }
    }

    private ArchiveFrame() {}

    /** Head size in GUI pixels per model pixel for a {@code width} x {@code height} window. */
    static int unit(int width, int height) {
        return Math.max(8, Math.min((width - 8) / HEAD_W, (height - 8) / HEAD_H));
    }

    /** One chunky case pixel, in GUI pixels. */
    static int chunk(int unit) {
        return Math.max(1, Math.round(unit / 16f));
    }

    static Glass paint(ArchiveCanvas c, int width, int height, String name) {
        int u = unit(width, height);
        int px = chunk(u);
        int hw = u * HEAD_W;
        int hh = u * HEAD_H;
        int hx = (width - hw) / 2;
        int hy = (height - hh) / 2;
        int half = u / 2;

        // shadow, then the notched case: 8x7 core over a 9x6 shell
        c.fill(hx + half, hy + px, hw - 2 * half, hh, CASE_DARK);
        c.fill(hx, hy + half + px, hw, hh - 2 * half, CASE_DARK);
        c.fill(hx + half, hy, hw - 2 * half, hh - px, CASE);
        c.fill(hx, hy + half, hw, hh - 2 * half - px, CASE);
        c.fill(hx + half, hy, hw - 2 * half, 2 * px, CASE_LIGHT);
        c.fill(hx, hy + half, px, hh - 2 * half - 2 * px, CASE_LIGHT);

        int gx = hx + u;
        int gy = hy + u;
        int gw = u * 7;
        int gh = u * 4;
        chamfer(c, gx - 2 * px, gy - 2 * px, gw + 4 * px, gh + 4 * px, GLASS_CUT + 1, px, GLASS_EDGE);
        chamfer(c, gx, gy, gw, gh, GLASS_CUT, px, ArchiveCanvas.CRT);
        c.fill(gx + 2 * px, gy + gh - 5 * px, 3 * px, 2 * px, GLINT);

        int chinTop = gy + gh + 2 * px;
        int fy = chinTop + (hy + hh - px - chinTop) / 2;
        int plateW = Math.min(hw / 3, c.width(name, 0.85f) + 10);
        int plateX = hx + half + px;
        c.fill(plateX, fy - 6, plateW, 12, PLATE_EDGE);
        c.fill(plateX + 1, fy - 5, plateW - 2, 10, PLATE);
        c.fitted(name, plateX + 4, fy - 3, 0.85f, plateW - 8, PLATE_INK);
        int slotW = hw / 3;
        c.fill(hx + (hw - slotW) / 2, fy - px, slotW, 2 * px, SLOT);
        int led = Math.max(3, 2 * px);
        c.fill(hx + hw - half - px - led, fy - led / 2, led, led, LED);
        return new Glass(gx, gy, gw, gh, hx, hy, hw, hh, px);
    }

    /** A filled rectangle whose corners are cut in {@code steps} chunky-pixel steps. */
    static void chamfer(ArchiveCanvas c, int x, int y, int w, int h, int steps, int px, int colour) {
        for (int row = 0; row < h; row += px) {
            int in = cut(Math.min(row, h - px - row) / px, steps) * px;
            c.fill(x + in, y + row, w - 2 * in, Math.min(px, h - row), colour);
        }
    }

    /** How many chunky pixels row {@code step} (from the top or bottom) is cut in by. */
    static int cut(int step, int steps) {
        return step < steps ? steps - step : 0;
    }

    /** Scanlines over the screen, following its cut corners. */
    static void scanlines(ArchiveCanvas c, Glass glass) {
        for (int row = 0; row < glass.h(); row += 2) {
            int in = cut(Math.min(row, glass.h() - glass.px() - row) / glass.px(), GLASS_CUT) * glass.px();
            c.fill(glass.x() + in, glass.y() + row, glass.w() - 2 * in, 1, SCANLINE);
        }
    }
}

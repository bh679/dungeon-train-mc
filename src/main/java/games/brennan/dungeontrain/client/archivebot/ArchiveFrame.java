package games.brennan.dungeontrain.client.archivebot;

/**
 * The computer the archive is shown on: a cream bezel, a dark glass screen with scanlines, and a
 * bottom strip with the bot's name plate, its book slot and a power light. Pure geometry plus paint.
 */
final class ArchiveFrame {

    static final int BEZEL = 0xFFD9D1BD;
    static final int BEZEL_DARK = 0xFFB9AF97;
    static final int BEZEL_LIGHT = 0xFFEBE5D6;
    static final int GLASS_EDGE = 0xFF2A2620;
    static final int INK = 0xFF5C5444;
    static final int PLATE = 0xFFC4BBA3;
    static final int PLATE_EDGE = 0xFF9A917A;
    static final int PLATE_INK = 0xFF3A352A;
    static final int LED = 0xFF5BD35B;
    private static final int SCANLINE = 0x38000000;

    static final int BEZEL_RADIUS = 10;
    static final int GLASS_RADIUS = 8;

    /** The screen's inner area, where programs draw, and the bezel around it (clicks outside it close). */
    record Glass(int x, int y, int w, int h, int bx, int by, int bw, int bh) {
        boolean inBezel(double mx, double my) {
            return mx >= bx && mx < bx + bw && my >= by && my < by + bh;
        }
    }

    private ArchiveFrame() {}

    /** Lay out and paint the frame for a {@code width} x {@code height} window; returns the glass. */
    static Glass paint(ArchiveCanvas c, int width, int height, String brand, String name, String online) {
        int margin = Math.max(4, Math.min(width, height) / 30);
        int bx = margin;
        int by = margin;
        int bw = width - margin * 2;
        int bh = height - margin * 2;
        int foot = Math.max(16, bh / 9);
        c.roundedFill(bx, by + 2, bw, bh - 2, BEZEL_RADIUS, BEZEL_DARK);
        c.roundedFill(bx, by, bw, bh - 2, BEZEL_RADIUS, BEZEL);
        c.fill(bx + BEZEL_RADIUS, by, bw - BEZEL_RADIUS * 2, 1, BEZEL_LIGHT);

        int pad = Math.max(5, bw / 40);
        int gx = bx + pad;
        int gy = by + pad;
        int gw = bw - pad * 2;
        int gh = bh - pad - foot;
        c.roundedFill(gx - 3, gy - 3, gw + 6, gh + 6, GLASS_RADIUS + 3, GLASS_EDGE);
        c.roundedFill(gx, gy, gw, gh, GLASS_RADIUS, ArchiveCanvas.CRT);

        int fy = gy + gh + 3 + (foot - 3) / 2 - 4;
        int x = gx + 2;
        c.text(brand, x, fy, 1f, INK);
        x += c.width(brand, 1f) + 6;
        int pw = c.width(name, 0.85f) + 8;
        c.fill(x, fy - 2, pw, 12, PLATE);
        c.box(x, fy - 2, pw, 12, PLATE_EDGE);
        c.text(name, x + 4, fy + 1, 0.85f, PLATE_INK);

        int slotW = Math.min(90, gw / 5);
        c.fill(gx + gw / 2 - slotW / 2, fy + 1, slotW, 4, GLASS_EDGE);

        int ow = c.width(online, 0.75f);
        c.text(online, gx + gw - ow - 10, fy + 1, 0.75f, INK);
        c.fill(gx + gw - 6, fy + 1, 5, 5, LED);
        return new Glass(gx, gy, gw, gh, bx, by, bw, bh);
    }

    /** Scanlines over the glass, drawn last so they sit over everything on it. */
    static void scanlines(ArchiveCanvas c, Glass glass) {
        for (int row = 0; row < glass.h(); row += 2) {
            int in = ArchiveCanvas.cornerInset(Math.min(row, glass.h() - 1 - row), GLASS_RADIUS);
            c.fill(glass.x() + in, glass.y() + row, glass.w() - in * 2, 1, SCANLINE);
        }
    }
}

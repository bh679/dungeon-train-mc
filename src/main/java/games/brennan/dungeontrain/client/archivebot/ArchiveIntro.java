package games.brennan.dungeontrain.client.archivebot;

import games.brennan.dungeontrain.client.render.archivebot.ArchiveBotFaces;
import games.brennan.dungeontrain.client.render.archivebot.ArchiveBotRenderer;

/**
 * The archive screen's opening when a player walks up and opens it: the robot's own face, its MENU face
 * typing into loading lines, then the face dissolves to black and the screen underneath dissolves in. The timing is pure logic
 * (unit tested); {@link #paint} draws it over the already painted screen.
 *
 * <p>The glass is 7x4 units, the face atlas frame 7x4 texels, so each face texel is one glass unit.</p>
 */
final class ArchiveIntro {

    enum Phase { FACE, LOADING, DISSOLVE_OUT, DISSOLVE_IN, DONE }

    static final long FACE_MS = 700;
    static final long LOADING_MS = 720;
    /** Each half of the dissolve: the face out to black, then the screen in from black. */
    static final long DISSOLVE_MS = 300;
    static final long OUT_FROM_MS = FACE_MS + LOADING_MS;
    static final long IN_FROM_MS = OUT_FROM_MS + DISSOLVE_MS;
    static final long TOTAL_MS = IN_FROM_MS + DISSOLVE_MS;
    /** The one blink while the face shows. */
    static final long BLINK_FROM_MS = 420;
    static final long BLINK_TO_MS = 520;
    /** Dissolve cells across and down the glass. */
    static final int COLS = 28;
    static final int ROWS = 16;

    private ArchiveIntro() {}

    static Phase phase(long ms) {
        if (ms < FACE_MS) return Phase.FACE;
        if (ms < OUT_FROM_MS) return Phase.LOADING;
        if (ms < IN_FROM_MS) return Phase.DISSOLVE_OUT;
        if (ms < TOTAL_MS) return Phase.DISSOLVE_IN;
        return Phase.DONE;
    }

    /** The face frame to show at {@code ms}: the idle face with one blink, then the MENU face. */
    static ArchiveBotFaces.Frame frame(long ms) {
        return frame(ms, false);
    }

    /** As {@link #frame(long)}; after a gift ({@code gift}) the heart stands in for the MENU face's loading lines. */
    static ArchiveBotFaces.Frame frame(long ms, boolean gift) {
        if (ms < FACE_MS) {
            boolean blink = ms >= BLINK_FROM_MS && ms < BLINK_TO_MS;
            return new ArchiveBotFaces.Frame(ArchiveBotFaces.Face.IDLE1, blink ? 1 : 0);
        }
        if (gift) return new ArchiveBotFaces.Frame(ArchiveBotFaces.Face.HAPPY, ArchiveBotFaces.HEART_FRAME);
        long into = Math.min(ms, OUT_FROM_MS - 1) - FACE_MS;
        return new ArchiveBotFaces.Frame(ArchiveBotFaces.Face.MENU, ArchiveBotFaces.Face.MENU.frameAt(into));
    }

    /** How far a half of the dissolve that starts at {@code from} has got, 0 to 1. */
    static float progress(long ms, long from) {
        return Math.max(0f, Math.min(1f, (ms - from) / (float) DISSOLVE_MS));
    }

    /** Whether cell ({@code col}, {@code row}) of the face has gone to black yet. */
    static boolean faceGone(int col, int row, int seed, long ms) {
        return passed(progress(ms, OUT_FROM_MS), threshold(col, row, seed));
    }

    /** Whether cell ({@code col}, {@code row}) of the screen has come in from black yet. */
    static boolean screenShown(int col, int row, int seed, long ms) {
        return passed(progress(ms, IN_FROM_MS), threshold(col, row, ~seed));
    }

    private static boolean passed(float p, float threshold) {
        if (p <= 0f) return false;
        if (p >= 1f) return true;
        return threshold < p;
    }

    /** A cell's place in the dissolve order, in [0, 1). */
    static float threshold(int col, int row, int seed) {
        int h = col * 0x9E3779B1 ^ row * 0x85EBCA6B ^ seed * 0xC2B2AE35;
        h ^= h >>> 15;
        h *= 0x2C1B3C6D;
        h ^= h >>> 12;
        h *= 0x297A2D39;
        h ^= h >>> 15;
        return (h >>> 8) / (float) (1 << 24);
    }

    /** Draw the opening over the screen at {@code ms}; nothing once it is done. */
    static void paint(ArchiveCanvas c, ArchiveFrame.Glass glass, int seed, long ms, boolean gift) {
        Phase phase = phase(ms);
        if (phase == Phase.DONE) return;
        if (phase == Phase.DISSOLVE_IN) {
            // The screen is painted underneath: cover the cells still black.
            for (int row = 0; row < ROWS; row++) {
                for (int col = 0; col < COLS; col++) {
                    if (!screenShown(col, row, seed, ms)) black(c, glass, col, row);
                }
            }
            return;
        }
        black(c, glass);
        ArchiveBotFaces.Frame frame = frame(ms, gift);
        if (phase != Phase.DISSOLVE_OUT) {
            face(c, glass, frame);
            return;
        }
        for (int row = 0; row < ROWS; row++) {
            for (int col = 0; col < COLS; col++) {
                if (faceGone(col, row, seed, ms)) continue;
                c.g.enableScissor(cellX(glass, col), cellY(glass, row), cellX(glass, col + 1), cellY(glass, row + 1));
                face(c, glass, frame);
                c.g.disableScissor();
            }
        }
    }

    private static int cellX(ArchiveFrame.Glass glass, int col) {
        return glass.x() + glass.w() * col / COLS;
    }

    private static int cellY(ArchiveFrame.Glass glass, int row) {
        return glass.y() + glass.h() * row / ROWS;
    }

    /** The whole glass, black. */
    private static void black(ArchiveCanvas c, ArchiveFrame.Glass glass) {
        ArchiveFrame.chamfer(c, glass.x(), glass.y(), glass.w(), glass.h(), ArchiveFrame.GLASS_CUT, glass.px(), ArchiveCanvas.CRT);
    }

    /** One cell of the glass, black; the edge cells keep the glass's cut corners. */
    private static void black(ArchiveCanvas c, ArchiveFrame.Glass glass, int col, int row) {
        int x0 = cellX(glass, col);
        int y0 = cellY(glass, row);
        int x1 = cellX(glass, col + 1);
        int y1 = cellY(glass, row + 1);
        boolean edge = row == 0 || col == 0 || row == ROWS - 1 || col == COLS - 1;
        if (!edge) {
            c.fill(x0, y0, x1 - x0, y1 - y0, ArchiveCanvas.CRT);
            return;
        }
        c.g.enableScissor(x0, y0, x1, y1);
        black(c, glass);
        c.g.disableScissor();
    }

    /** How much of the glass the face takes, so it sits clear of the frame. */
    static final float FACE_FILL = 0.72f;

    /** The face, centred, each texel its own square with a thin gap, so the loading lines read as lines. */
    private static void face(ArchiveCanvas c, ArchiveFrame.Glass glass, ArchiveBotFaces.Frame frame) {
        int fw = ArchiveBotFaces.FRAME_W;
        int fh = ArchiveBotFaces.FRAME_H;
        int s = Math.max(2, Math.round(Math.min(glass.w() / (float) fw, glass.h() / (float) fh) * FACE_FILL));
        int gap = Math.max(1, s / 12);
        int ox = glass.x() + (glass.w() - s * fw) / 2;
        int oy = glass.y() + (glass.h() - s * fh) / 2;
        for (int j = 0; j < fh; j++) {
            for (int i = 0; i < fw; i++) {
                c.g.blit(ArchiveBotRenderer.FACE_TEXTURE, ox + i * s + gap, oy + j * s + gap, s - 2 * gap, s - 2 * gap,
                    frame.u() + i, frame.v() + j, 1, 1, ArchiveBotFaces.ATLAS_W, ArchiveBotFaces.ATLAS_H);
            }
        }
    }
}

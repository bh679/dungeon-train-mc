package games.brennan.dungeontrain.client.loadingnews;

import net.minecraft.client.gui.GuiGraphics;

/**
 * The loading changelog's arrows and play button: drawn as small pixel shapes (no font glyphs, so
 * they look the same in every language) beside and under the changelog text, with their click
 * boxes kept for {@link ChangelogNavInput}. Render thread only.
 */
public final class ChangelogNav {

    /** Gap between the text block and each arrow. */
    private static final int ARROW_GAP = 8;
    /** Chevron and triangle size: 4 wide, 7 tall. */
    private static final int SHAPE_W = 4;
    private static final int SHAPE_H = 7;
    /** Extra click room around each shape. */
    private static final int HIT_PAD = 6;

    public enum Hit { NONE, BACK, FORWARD, PLAY }

    private record Box(int x0, int y0, int x1, int y1) {
        boolean contains(double x, double y) {
            return x >= x0 && x < x1 && y >= y0 && y < y1;
        }
    }

    private static Box back;
    private static Box forward;
    private static Box play;
    private static long drawnAtNanos;

    private ChangelogNav() {}

    /**
     * Draws the arrows either side of a text block {@code blockH} tall at {@code top}, centred on
     * {@code cx} and {@code maxWidth} wide, and the play button under it when paused.
     */
    public static void draw(GuiGraphics g, int cx, int top, int maxWidth, int blockH, boolean paused,
                            int dimColor, int brightColor) {
        int color = paused ? brightColor : dimColor;
        int midY = top + Math.max(0, blockH - 2) / 2 - SHAPE_H / 2;
        int leftX = cx - maxWidth / 2 - ARROW_GAP - SHAPE_W;
        int rightX = cx + maxWidth / 2 + ARROW_GAP;
        for (int r = 0; r < SHAPE_H; r++) {
            int lean = Math.abs(SHAPE_H / 2 - r);
            g.fill(leftX + lean, midY + r, leftX + lean + 1, midY + r + 1, color);
            int rx = rightX + (SHAPE_W - 1) - lean;
            g.fill(rx, midY + r, rx + 1, midY + r + 1, color);
        }
        back = padded(leftX, midY);
        forward = padded(rightX, midY);

        if (paused) {
            int px = cx - SHAPE_W / 2;
            int py = top + blockH + 2;
            for (int r = 0; r < SHAPE_H; r++) {
                int w = SHAPE_W - Math.abs(SHAPE_H / 2 - r);
                g.fill(px, py + r, px + w, py + r + 1, brightColor);
            }
            play = padded(px, py);
        } else {
            play = null;
        }
        drawnAtNanos = System.nanoTime();
    }

    /** No changelog on screen: nothing to click. */
    public static void clear() {
        back = forward = play = null;
    }

    /** What a click at gui ({@code x}, {@code y}) hits, if the arrows were drawn in the last moment. */
    public static Hit hit(double x, double y) {
        if (System.nanoTime() - drawnAtNanos > 500_000_000L) return Hit.NONE;
        if (back != null && back.contains(x, y)) return Hit.BACK;
        if (forward != null && forward.contains(x, y)) return Hit.FORWARD;
        if (play != null && play.contains(x, y)) return Hit.PLAY;
        return Hit.NONE;
    }

    /** True while the arrows are on screen (drawn in the last moment). */
    public static boolean showing() {
        return back != null && System.nanoTime() - drawnAtNanos <= 500_000_000L;
    }

    private static Box padded(int x, int y) {
        return new Box(x - HIT_PAD, y - HIT_PAD, x + SHAPE_W + HIT_PAD, y + SHAPE_H + HIT_PAD);
    }
}

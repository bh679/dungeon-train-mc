package games.brennan.dungeontrain.client.loadingnews;

import com.mojang.blaze3d.platform.Window;
import games.brennan.dungeontrain.client.LoadingScreenTheme;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/**
 * The tiny "− 1× +" under the loading screen's story or update. It fades in only while the mouse is
 * over the text, and sets {@link LoadingTextSpeed}. Clicks and scrolling arrive through
 * {@link SpeedHoverInput}. Render thread only.
 */
public final class SpeedHover {

    /** Minus and plus size, square. */
    private static final int SHAPE = 5;
    /** Gap between the speed and each button. */
    private static final int GAP = 8;
    /** Extra click room around each button. */
    private static final int HIT_PAD = 6;
    /** Room above the text that still counts as over it. */
    private static final int ZONE_PAD = 4;
    /** Gap between the text and the row, as for the changelog's play button. */
    private static final int ROW_GAP = 2;
    /** Digits' height in the vanilla font. */
    private static final int ROW_H = 8;
    /** The widest speed shown, so the buttons never move as it changes. */
    private static final String WIDEST = "0.75×";

    private static final long FADE_NANOS = 150_000_000L;
    private static final long STALE_NANOS = 500_000_000L;
    /** The font draws text this faint as solid instead. */
    private static final int MIN_TEXT_ALPHA = 4;

    record Box(int x0, int y0, int x1, int y1) {
        boolean contains(double x, double y) {
            return x >= x0 && x < x1 && y >= y0 && y < y1;
        }
    }

    /** Where everything goes: the hover area, the two buttons' click boxes, and the row's top. */
    record Layout(Box zone, Box minus, Box plus, int rowY) {}

    private static Layout layout;
    private static boolean hovered;
    private static float shown;
    private static long drawnAtNanos;
    /** The row stays at the lowest place it has had while hovered, so a longer line can't move it about. */
    private static int heldRowY;

    /** The mouse has to move once per loading: it may be resting here from clicking a world. */
    private static boolean mouseSeen;
    private static boolean mouseMoved;
    private static double firstX;
    private static double firstY;

    private SpeedHover() {}

    static Layout layout(int cx, int top, int maxWidth, int rowY, int labelW) {
        int minusX = cx - labelW / 2 - GAP - SHAPE;
        int plusX = cx + labelW / 2 + GAP;
        int y = rowY + (ROW_H - SHAPE) / 2;
        return new Layout(
                new Box(cx - maxWidth / 2, top - ZONE_PAD, cx + maxWidth / 2, rowY + ROW_H + ZONE_PAD),
                button(minusX, y), button(plusX, y), rowY);
    }

    private static Box button(int x, int y) {
        return new Box(x - HIT_PAD, y - HIT_PAD, x + SHAPE + HIT_PAD, y + SHAPE + HIT_PAD);
    }

    /**
     * Draws the control under a text block from {@code top} to {@code bottom}, centred on {@code cx},
     * as far as it has faded in.
     */
    public static void draw(GuiGraphics g, Font font, int cx, int top, int bottom, int maxWidth, float alpha) {
        Minecraft mc = Minecraft.getInstance();
        Window window = mc.getWindow();
        double mx = mc.mouseHandler.xpos() * window.getGuiScaledWidth() / window.getScreenWidth();
        double my = mc.mouseHandler.ypos() * window.getGuiScaledHeight() / window.getScreenHeight();
        noteMouse(mx, my);

        int rowY = Math.max(bottom + ROW_GAP, heldRowY);
        layout = layout(cx, top, maxWidth, rowY, font.width(WIDEST));
        hovered = mouseMoved && layout.zone().contains(mx, my);
        heldRowY = hovered || shown > 0f ? rowY : 0;

        long now = System.nanoTime();
        float step = Math.min(1f, (now - drawnAtNanos) / (float) FADE_NANOS);
        shown = Math.max(0f, Math.min(1f, shown + (hovered ? step : -step)));
        drawnAtNanos = now;
        if (shown <= 0f) return;

        int percent = ClientDisplayConfig.getLoadingTextSpeedPercent();
        float a = alpha * shown;
        drawButton(g, layout.minus(), false, buttonColor(layout.minus(), mx, my, a,
                percent <= ClientDisplayConfig.MIN_LOADING_TEXT_SPEED));
        drawButton(g, layout.plus(), true, buttonColor(layout.plus(), mx, my, a,
                percent >= ClientDisplayConfig.MAX_LOADING_TEXT_SPEED));
        int labelColor = LoadingScreenTheme.scaleAlpha(LoadingScreenTheme.TIP_TEXT, a);
        if ((labelColor >>> 24) >= MIN_TEXT_ALPHA) {
            g.drawCenteredString(font, LoadingTextSpeed.label(percent), cx, rowY, labelColor);
        }
    }

    /** Nothing to change right now: an update is paused, and its play button has this spot. */
    public static void hide() {
        layout = null;
        hovered = false;
        shown = 0f;
        heldRowY = 0;
    }

    /** A new loading: hidden until the mouse moves again. */
    public static void restart() {
        hide();
        mouseSeen = false;
        mouseMoved = false;
    }

    /** -1 for a click on minus, 1 on plus, 0 for neither. */
    static int buttonAt(double x, double y) {
        if (!over(x, y)) return 0;
        if (layout.minus().contains(x, y)) return -1;
        return layout.plus().contains(x, y) ? 1 : 0;
    }

    /** Whether ({@code x}, {@code y}) is over the text or the control, with the control on screen. */
    static boolean over(double x, double y) {
        return layout != null && hovered && System.nanoTime() - drawnAtNanos <= STALE_NANOS
                && layout.zone().contains(x, y);
    }

    private static void noteMouse(double x, double y) {
        if (!mouseSeen) {
            mouseSeen = true;
            firstX = x;
            firstY = y;
        } else if (x != firstX || y != firstY) {
            mouseMoved = true;
        }
    }

    private static int buttonColor(Box box, double mx, double my, float alpha, boolean atEnd) {
        int color = atEnd ? LoadingScreenTheme.DIM_ARROW
                : box.contains(mx, my) ? LoadingScreenTheme.TITLE_TEAL : LoadingScreenTheme.TIP_LABEL;
        return LoadingScreenTheme.scaleAlpha(color, alpha);
    }

    private static void drawButton(GuiGraphics g, Box box, boolean plus, int color) {
        int x = box.x0() + HIT_PAD;
        int y = box.y0() + HIT_PAD;
        int mid = SHAPE / 2;
        g.fill(x, y + mid, x + SHAPE, y + mid + 1, color);
        if (!plus) return;
        g.fill(x + mid, y, x + mid + 1, y + mid, color);
        g.fill(x + mid, y + mid + 1, x + mid + 1, y + SHAPE, color);
    }
}

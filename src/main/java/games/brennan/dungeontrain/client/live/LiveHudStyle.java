package games.brennan.dungeontrain.client.live;

import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.jetbrains.annotations.Nullable;

/**
 * The Live Eye HUD's one look, shared by the status line ({@link LiveRecOverlay}), the name tag
 * ({@link StreamNameTag}), the pinned box ({@link LiveHeadViewer}) and their buttons: dark strips with
 * notched corners, hairline light frames, and red for live. Everything is whole GUI pixels.
 */
final class LiveHudStyle {

    static final int WHITE = 0xFFFFFFFF;
    /** Secondary text: "is live", the mic hint. */
    static final int GREY = 0xFFC4C4C4;
    /** The stream's running time. */
    static final int SOFT_WHITE = 0xFFE4E4E4;
    static final int RED = 0xFFFF4242;
    private static final int CORNER = 0xF0FFFFFF;
    private static final int CORNER_SHADOW = 0x80000000;
    private static final int DIVIDER = 0x48FFFFFF;
    /** The card, after Jade's tooltip: near-black, its one-pixel edge fading from grey to darker grey. */
    private static final int CARD = 0xCC131313;
    private static final int CARD_HOVER = 0xD8343434;
    private static final int EDGE_TOP = 0xD9565656;
    private static final int EDGE_BOTTOM = 0xD9303030;
    private static final int EDGE_HOVER = 0xF0B8B8B8;
    private static final int DANGER_CARD = 0xD1280E0E;
    private static final int DANGER_CARD_HOVER = 0xE0701818;

    /** The viewfinder's corners: this far in from the screen's edges, arms this long, one pixel thick. */
    static final int CORNER_INSET = 8;
    static final int CORNER_LEN = 16;

    /** The Perks page and the recap have their own top row (title, exit): the whole HUD starts this much lower there. */
    static final int TOP_ROW_INSET = 10;

    private LiveHudStyle() {}

    /** How much lower than usual the top of the HUD (corners, status line, pinned box) starts over {@code screenClass}. */
    static int topInset(@Nullable String screenClass) {
        return LivePostMortem.hasTopRow(screenClass) ? TOP_ROW_INSET : 0;
    }

    static int topInset(Minecraft mc) {
        return topInset(mc.screen == null ? null : mc.screen.getClass().getName());
    }

    /** The card everything in the HUD sits on. */
    static void card(GuiGraphics g, LiveHeadViewer.Box b) {
        card(g, b.x(), b.y(), b.w(), b.h(), 1, CARD, EDGE_TOP, EDGE_BOTTOM);
    }

    /** {@link #card(GuiGraphics, LiveHeadViewer.Box)} drawn in window pixels, {@code line} of them to a GUI pixel. */
    static void card(GuiGraphics g, int x, int y, int w, int h, int line) {
        card(g, x, y, w, h, line, CARD, EDGE_TOP, EDGE_BOTTOM);
    }

    /** Fill, then an edge {@code line} thick with its corners cut; no pixel is filled twice. */
    private static void card(GuiGraphics g, int x, int y, int w, int h, int line, int fill, int top, int bottom) {
        int right = x + w, low = y + h;
        g.fill(x + line, y + line, right - line, low - line, fill);
        g.fill(x + line, y, right - line, y + line, top);
        g.fill(x + line, low - line, right - line, low, bottom);
        g.fillGradient(x, y + line, x + line, low - line, top, bottom);
        g.fillGradient(right - line, y + line, right, low - line, top, bottom);
    }

    /** A filled box with a {@code notch}-sized square missing from each corner; no pixel is filled twice. */
    static void notched(GuiGraphics g, int x, int y, int w, int h, int notch, int color) {
        g.fill(x + notch, y, x + w - notch, y + h, color);
        g.fill(x, y + notch, x + notch, y + h - notch, color);
        g.fill(x + w - notch, y + notch, x + w, y + h - notch, color);
    }

    /** All four viewfinder corners on a {@code w}×{@code h} screen, the top two {@code topInset} lower, with a shadow so they read on a bright sky. */
    static void corners(GuiGraphics g, int w, int h, int topInset) {
        for (int pass = 0; pass < 2; pass++) {
            int off = pass == 0 ? 1 : 0;
            int color = pass == 0 ? CORNER_SHADOW : CORNER;
            int left = CORNER_INSET + off, top = CORNER_INSET + topInset + off;
            int right = w - CORNER_INSET + off, bottom = h - CORNER_INSET + off;
            for (int y : new int[] {top, bottom - 1}) {
                g.fill(left, y, left + CORNER_LEN, y + 1, color);
                g.fill(right - CORNER_LEN, y, right, y + 1, color);
            }
            for (int x : new int[] {left, right - 1}) {
                g.fill(x, top + 1, x + 1, top + CORNER_LEN, color);
                g.fill(x, bottom - CORNER_LEN, x + 1, bottom - 1, color);
            }
        }
    }

    /** The hairline between two parts of the status line. */
    static void divider(GuiGraphics g, int x, int y) {
        g.fill(x, y, x + 1, y + 7, DIVIDER);
    }

    /** The card a picture sits in, showing {@link LiveHeadViewer#BORDER} pixels all round it. */
    static void pictureFrame(GuiGraphics g, LiveHeadViewer.Box b) {
        int pad = LiveHeadViewer.BORDER;
        card(g, new LiveHeadViewer.Box(b.x() - pad, b.y() - pad, b.w() + 2 * pad, b.h() + 2 * pad));
    }

    /** A card that can be clicked: lighter under the cursor. {@code danger}: the red-edged one. */
    static void button(GuiGraphics g, LiveHeadViewer.Box b, boolean hover, boolean danger) {
        int fill = danger ? (hover ? DANGER_CARD_HOVER : DANGER_CARD) : (hover ? CARD_HOVER : CARD);
        int top = danger ? RED : hover ? EDGE_HOVER : EDGE_TOP;
        card(g, b.x(), b.y(), b.w(), b.h(), 1, fill, top, danger || hover ? top : EDGE_BOTTOM);
    }

    /** Draws a mask's runs ({@link LiveRecOverlay#spans}) with its top-left at ({@code x}, {@code y}). */
    static void mask(GuiGraphics g, int[][] spans, int x, int y, int color) {
        for (int[] run : spans) g.fill(x + run[0], y + run[2], x + run[1], y + run[2] + 1, color);
    }

    /** The cursor in GUI pixels, {x, y}. */
    static double[] mouse(Minecraft mc) {
        Window window = mc.getWindow();
        return new double[] {
            mc.mouseHandler.xpos() * window.getGuiScaledWidth() / window.getScreenWidth(),
            mc.mouseHandler.ypos() * window.getGuiScaledHeight() / window.getScreenHeight()};
    }
}

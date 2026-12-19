package games.brennan.dungeontrain.client.live;

import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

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
    static final int STRIP = 0xC0000000;
    private static final int CORNER = 0xF0FFFFFF;
    private static final int CORNER_SHADOW = 0x80000000;
    private static final int DIVIDER = 0x70FFFFFF;
    private static final int FRAME = 0xB0FFFFFF;
    private static final int FRAME_SHADOW = 0x60000000;
    private static final int BUTTON_FRAME = 0xC0FFFFFF;
    private static final int BUTTON_FILL = 0x70000000;
    private static final int BUTTON_FILL_HOVER = 0x90505050;
    private static final int DANGER_FILL = 0xA0301010;
    private static final int DANGER_FILL_HOVER = 0xC0701818;

    /** The viewfinder's corners: this far in from the screen's edges, arms this long, one pixel thick. */
    static final int CORNER_INSET = 8;
    static final int CORNER_LEN = 16;

    private LiveHudStyle() {}

    /** A dark strip with its four corner pixels cut. */
    static void strip(GuiGraphics g, LiveHeadViewer.Box b) {
        notched(g, b.x(), b.y(), b.w(), b.h(), 1, STRIP);
    }

    /** A filled box with a {@code notch}-sized square missing from each corner; no pixel is filled twice. */
    static void notched(GuiGraphics g, int x, int y, int w, int h, int notch, int color) {
        g.fill(x + notch, y, x + w - notch, y + h, color);
        g.fill(x, y + notch, x + notch, y + h - notch, color);
        g.fill(x + w - notch, y + notch, x + w, y + h - notch, color);
    }

    /** All four viewfinder corners on a {@code w}×{@code h} screen, with a shadow so they read on a bright sky. */
    static void corners(GuiGraphics g, int w, int h) {
        for (int pass = 0; pass < 2; pass++) {
            int off = pass == 0 ? 1 : 0;
            int color = pass == 0 ? CORNER_SHADOW : CORNER;
            int left = CORNER_INSET + off, top = CORNER_INSET + off;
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

    /** The light frame round a picture, on its one-pixel border, with a soft dark line outside it. */
    static void pictureFrame(GuiGraphics g, LiveHeadViewer.Box b) {
        g.renderOutline(b.x() - 2, b.y() - 2, b.w() + 4, b.h() + 4, FRAME_SHADOW);
        g.renderOutline(b.x() - 1, b.y() - 1, b.w() + 2, b.h() + 2, FRAME);
    }

    /** A thin outlined button; lighter under the cursor. {@code danger}: the red one. */
    static void button(GuiGraphics g, LiveHeadViewer.Box b, boolean hover, boolean danger) {
        int fill = danger ? (hover ? DANGER_FILL_HOVER : DANGER_FILL) : (hover ? BUTTON_FILL_HOVER : BUTTON_FILL);
        g.fill(b.x() + 1, b.y() + 1, b.x() + b.w() - 1, b.y() + b.h() - 1, fill);
        int frame = danger ? RED : hover ? WHITE : BUTTON_FRAME;
        g.renderOutline(b.x(), b.y(), b.w(), b.h(), frame);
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

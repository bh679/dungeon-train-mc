package games.brennan.dungeontrain.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * The page row the photo screens share: the page's name between two arrows, {@code <  Now  >}. An arrow with
 * nowhere to go is greyed out. The left and right arrow keys turn the page too.
 */
final class EarnedPhotoPager {

    /** Half the distance between the arrows' centres, and the edge of an arrow's click box. */
    private static final int REACH = 60;
    private static final int BOX = 16;

    private EarnedPhotoPager() {}

    static void draw(GuiGraphics g, Font font, Component name, int page, int pages, int width, int y,
                     int mouseX, int mouseY) {
        g.drawCenteredString(font, name, width / 2, y, 0xFFFFE08A);
        int over = hit(mouseX, mouseY, width, y);
        g.drawCenteredString(font, "<", width / 2 - REACH, y, colour(page > 0, over < 0));
        g.drawCenteredString(font, ">", width / 2 + REACH, y, colour(page < pages - 1, over > 0));
    }

    private static int colour(boolean enabled, boolean hovered) {
        if (!enabled) return 0xFF555555;
        return hovered ? 0xFFFFFFFF : 0xFFCCCCCC;
    }

    /** -1 on the left arrow, 1 on the right one, 0 elsewhere. */
    static int hit(double mouseX, double mouseY, int width, int y) {
        if (Math.abs(mouseY - (y + 4)) > BOX / 2.0) return 0;
        if (Math.abs(mouseX - (width / 2.0 - REACH)) <= BOX / 2.0) return -1;
        return Math.abs(mouseX - (width / 2.0 + REACH)) <= BOX / 2.0 ? 1 : 0;
    }

    /** The page turn {@code keyCode} asks for: -1, 1, or 0 for any other key. */
    static int turn(int keyCode) {
        if (keyCode == GLFW.GLFW_KEY_LEFT) return -1;
        return keyCode == GLFW.GLFW_KEY_RIGHT ? 1 : 0;
    }

    /** {@code page} moved by {@code step}, kept within {@code pages}. */
    static int moved(int page, int step, int pages) {
        return Math.max(0, Math.min(pages - 1, page + step));
    }
}

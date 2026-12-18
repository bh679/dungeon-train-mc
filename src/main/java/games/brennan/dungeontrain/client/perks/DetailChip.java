package games.brennan.dungeontrain.client.perks;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** A small button on a perk's details card. */
public final class DetailChip {

    /** Where the button was drawn. */
    public record Hit(int x0, int y0, int x1, int y1) {
        public boolean contains(double mx, double my) {
            return mx >= x0 && mx < x1 && my >= y0 && my < y1;
        }
    }

    private static final int BG = 0x2A2F55, BG_HOVER = 0x3C4378, EDGE = 0x556088;

    private DetailChip() {}

    /** Draws the button from {@code x}; null when there is no room before {@code right}. */
    public static Hit draw(GuiGraphics g, Font font, Component label, int x, int y, int right, int h, int pad, int a,
                           double mx, double my) {
        int w = font.width(label) + pad * 2;
        if (x + w > right) return null;
        Hit hit = new Hit(x, y, x + w, y + h);
        int bg = hit.contains(mx, my) ? BG_HOVER : BG;
        g.fill(x, y, x + w, y + h, ((int) (a * 0.95) << 24) | bg);
        g.renderOutline(x, y, w, h, (a << 24) | EDGE);
        g.drawString(font, label, x + pad, y + (h - font.lineHeight) / 2 + 1, (a << 24) | (SkyPalette.FG & 0xFFFFFF), false);
        return hit;
    }
}

package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.client.trainperks.FollowingChip;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.CommonComponents;

/**
 * The way into and out of a perk's second screen ({@link PerkPane}): the button at the right end of the
 * card's stat row, the Back button, and which perk's screen is open.
 */
final class PerkPaneHost {

    private static final int ICON = 9, ICON_GAP = 3;
    private static final String ARROW = " >";
    private static final int BG = 0x2A2F55, BG_HOVER = 0x3C4378, EDGE = 0x556088;

    private String openFor;
    private FollowingChip.Hit buttonHit, backHit;

    /** Whether {@code perkId}'s second screen is the one to show. */
    boolean showing(String perkId) {
        return openFor != null && openFor.equals(perkId);
    }

    void close() {
        openFor = null;
        backHit = null;
    }

    /** Another perk was kept, or none: its screen is done with. A star only brushed past leaves it open. */
    void keptPerk(String perkId) {
        if (openFor != null && !openFor.equals(perkId)) close();
    }

    /** A click on the button or Back. Returns true when it acted. */
    boolean click(String perkId, double mx, double my) {
        boolean open = showing(perkId);
        FollowingChip.Hit hit = open ? backHit : buttonHit;
        if (hit == null || !hit.contains(mx, my)) return false;
        close();
        if (!open) openFor = perkId;
        buttonHit = null;
        return true;
    }

    static int buttonWidth(Font font, PerkPane pane, int pad) {
        return pad * 2 + ICON + ICON_GAP + font.width(pane.label()) + font.width(ARROW);
    }

    /** The button, ending at {@code right}; none for a perk with no second screen ({@code pane} null). */
    void renderButton(GuiGraphics g, Font font, PerkPane pane, int right, int y, int h, int pad, int a, double mx, double my) {
        buttonHit = null;
        if (pane == null) return;
        int w = buttonWidth(font, pane, pad), x = right - w;
        buttonHit = new FollowingChip.Hit(x, y, right, y + h);
        g.fill(x, y, right, y + h, ((int) (a * 0.95) << 24) | (buttonHit.contains(mx, my) ? BG_HOVER : BG));
        g.renderOutline(x, y, w, h, (a << 24) | EDGE);
        pane.icon(g, x + pad, y + (h - ICON) / 2, ICON, net.minecraft.Util.getMillis(), a);
        g.drawString(font, pane.label().getString() + ARROW, x + pad + ICON + ICON_GAP, y + (h - font.lineHeight) / 2 + 1,
            (a << 24) | (SkyPalette.FG & 0xFFFFFF), false);
    }

    /** The open screen with its Back button, in the bar whose top is {@code top}. */
    void render(GuiGraphics g, Font font, PerkPane pane, String name, int colour, int x, int right, int top, int chipH, int pad,
                int points, boolean thisLife, int a, double mx, double my) {
        int backX = right - font.width(CommonComponents.GUI_BACK) - pad * 2;
        backHit = FollowingChip.draw(g, font, CommonComponents.GUI_BACK, backX, top + 3, right, chipH, pad, a, mx, my);
        pane.render(g, font, name, colour, new PerkPane.Area(x, right, top, backX, thisLife), points, a, mx, my);
    }
}

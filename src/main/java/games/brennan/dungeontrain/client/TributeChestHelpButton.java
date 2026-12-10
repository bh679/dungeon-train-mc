package games.brennan.dungeontrain.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * The small "?" in the Tribute Chest screen's title row. Hovering it says where the chest's items go:
 * the train's Tribute Vaults pay out of it. Clicking does nothing; it is a tooltip anchor, not an action.
 *
 * <p>Drawn with {@link GuiGraphics#fill} as a raised button in vanilla's container greys, so it needs no
 * texture and sits in the chest frame like part of it.</p>
 */
@OnlyIn(Dist.CLIENT)
public final class TributeChestHelpButton extends AbstractWidget {

    public static final int SIZE = 9;

    static final String HELP_KEY = "gui.dungeontrain.tribute_chest.help";

    private static final int EDGE = 0xFF373737;
    private static final int LIGHT = 0xFFFFFFFF;
    private static final int SHADE = 0xFF555555;
    private static final int FACE = 0xFF8B8B8B;
    private static final int FACE_HOVER = 0xFFA8B6FF;
    private static final int GLYPH = 0xFFFFFFFF;
    private static final int GLYPH_SHADOW = 0xFF3F3F3F;

    public TributeChestHelpButton(int x, int y) {
        super(x, y, SIZE, SIZE, Component.translatable(HELP_KEY));
        setTooltip(Tooltip.create(Component.translatable(HELP_KEY)));
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int x0 = getX();
        int y0 = getY();
        g.fill(x0, y0, x0 + SIZE, y0 + SIZE, EDGE);
        g.fill(x0 + 1, y0 + 1, x0 + SIZE - 1, y0 + SIZE - 1, SHADE);
        g.fill(x0 + 1, y0 + 1, x0 + SIZE - 2, y0 + SIZE - 2, LIGHT);
        g.fill(x0 + 2, y0 + 2, x0 + SIZE - 2, y0 + SIZE - 2, isHovered() ? FACE_HOVER : FACE);
        drawGlyph(g, x0 + 3, y0 + 2, GLYPH_SHADOW, 1);
        drawGlyph(g, x0 + 3, y0 + 2, GLYPH, 0);
    }

    /** A 3x5 pixel "?": top bar, right side, middle step, gap, dot. */
    private static void drawGlyph(GuiGraphics g, int x, int y, int colour, int offset) {
        int ox = x + offset;
        int oy = y + offset;
        g.fill(ox, oy, ox + 3, oy + 1, colour);
        g.fill(ox + 2, oy + 1, ox + 3, oy + 2, colour);
        g.fill(ox + 1, oy + 2, ox + 2, oy + 3, colour);
        g.fill(ox + 1, oy + 4, ox + 2, oy + 5, colour);
    }

    /** Silent: the button has no action, so a click sound would promise one. */
    @Override
    public void playDownSound(SoundManager soundManager) {
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput out) {
        defaultButtonNarrationText(out);
    }
}

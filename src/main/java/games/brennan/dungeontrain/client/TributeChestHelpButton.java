package games.brennan.dungeontrain.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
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

    public static final int SIZE = 12;

    static final String HELP_KEY = "gui.dungeontrain.tribute_chest.help";

    private static final int EDGE = 0xFF373737;
    private static final int LIGHT = 0xFFFFFFFF;
    private static final int SHADE = 0xFF555555;
    private static final int FACE = 0xFF8B8B8B;
    private static final int GLYPH = 0xFFFFFFFF;
    /** Vanilla's hovered-button text colour. */
    private static final int GLYPH_HOVER = 0xFFFFFFA0;

    public TributeChestHelpButton(int x, int y) {
        super(x, y, SIZE, SIZE, Component.translatable(HELP_KEY));
        setTooltip(Tooltip.create(Component.translatable(HELP_KEY)));
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int x0 = getX();
        int y0 = getY();
        // A raised vanilla button: dark outline, white top-left bevel, grey bottom-right, grey face.
        g.fill(x0, y0, x0 + SIZE, y0 + SIZE, EDGE);
        g.fill(x0 + 1, y0 + 1, x0 + SIZE - 1, y0 + SIZE - 1, SHADE);
        g.fill(x0 + 1, y0 + 1, x0 + SIZE - 2, y0 + SIZE - 2, LIGHT);
        g.fill(x0 + 2, y0 + 2, x0 + SIZE - 2, y0 + SIZE - 2, FACE);
        // The game's own "?" (5x7 pixels), centred on the 8x8 face; yellow on hover, as vanilla buttons do.
        Font font = Minecraft.getInstance().font;
        g.drawString(font, "?", x0 + 4, y0 + 3, isHovered() ? GLYPH_HOVER : GLYPH, false);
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

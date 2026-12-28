package games.brennan.dungeontrain.client.engine;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

/**
 * The book on the Drifting Engine Block's screen that opens its Logbook: the recipe book's own button, with the number
 * of visits in its corner as a stack count.
 */
public final class LogbookButton extends Button {

    /** The recipe book button's size. */
    private static final int WIDTH = 20, HEIGHT = 18;
    private static final int MAX_SHOWN = 99, COUNT_COLOUR = 0xFFFFFF, OUTLINE_COLOUR = 0x202020;
    /** The count's corner: its right edge from the button's left, and its top from the button's top. */
    private static final int COUNT_RIGHT = 19, COUNT_TOP = 9;

    private final String count;

    public LogbookButton(int x, int y, int visits, Runnable toggle) {
        super(x, y, WIDTH, HEIGHT, Component.translatable("gui.dungeontrain.logbook"), b -> toggle.run(), DEFAULT_NARRATION);
        this.count = countLabel(visits);
        setTooltip(Tooltip.create(getMessage()));
    }

    /** The count in the corner: nothing for none, and "99+" once two digits run out. */
    static String countLabel(int visits) {
        if (visits <= 0) return "";
        return visits > MAX_SHOWN ? MAX_SHOWN + "+" : Integer.toString(visits);
    }

    @Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.blitSprite(RecipeBookComponent.RECIPE_BUTTON_SPRITES.get(isActive(), isHoveredOrFocused()), getX(), getY(), width, height);
        if (count.isEmpty()) return;
        // Outlined, as glowing sign text is: white digits are lost on the book's pages.
        Font font = Minecraft.getInstance().font;
        font.drawInBatch8xOutline(FormattedCharSequence.forward(count, Style.EMPTY), getX() + COUNT_RIGHT - font.width(count), getY() + COUNT_TOP,
                COUNT_COLOUR, OUTLINE_COLOUR, graphics.pose().last().pose(), graphics.bufferSource(), LightTexture.FULL_BRIGHT);
        graphics.flush();
    }
}

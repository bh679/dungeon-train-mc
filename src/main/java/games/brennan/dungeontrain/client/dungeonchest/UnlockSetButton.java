package games.brennan.dungeontrain.client.dungeonchest;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** The button on the next set's page: "Unlock set 2", an emerald and the price, green when the bank covers it. */
final class UnlockSetButton extends Button {

    static final int HEIGHT = 20, MIN_WIDTH = 120, MAX_WIDTH = 162;
    /** The emerald between the words and the price, its space included. */
    private static final int ICON = 18;
    private static final int MARGIN = 6;
    private static final int TEXT_OFF = 0xA0A0A0;

    private static final ItemStack EMERALD = new ItemStack(Items.EMERALD);

    private final String price;

    UnlockSetButton(Font font, int centerX, int y, Component message, String price, OnPress onPress) {
        super(0, y, width(font, message, price), HEIGHT, message, onPress, DEFAULT_NARRATION);
        this.price = price;
        setX(centerX - getWidth() / 2);
    }

    private static int width(Font font, Component message, String price) {
        return Math.clamp(font.width(message) + ICON + font.width(price) + 2 * MARGIN, MIN_WIDTH, MAX_WIDTH);
    }

    @Override
    public void renderString(GuiGraphics graphics, Font font, int color) {
        int words = Math.min(font.width(getMessage()), getWidth() - ICON - font.width(price) - 2 * MARGIN);
        int x = getX() + (getWidth() - words - ICON - font.width(price)) / 2;
        int y = getY() + (HEIGHT - 8) / 2;
        // Words too long for the button scroll, as vanilla's do.
        renderScrollingString(graphics, font, getMessage(), x, getY(), x + words, getY() + HEIGHT,
            active ? color : TEXT_OFF);
        graphics.renderItem(EMERALD, x + words + 1, getY() + 2);
        graphics.drawString(font, price, x + words + ICON, y,
            active ? DungeonChestScreen.AFFORDABLE : DungeonChestScreen.TOO_DEAR);
    }
}

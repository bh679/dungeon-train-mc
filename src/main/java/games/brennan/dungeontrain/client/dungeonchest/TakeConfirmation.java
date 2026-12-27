package games.brennan.dungeontrain.client.dungeonchest;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;

/**
 * The question asked before a dear item is taken early: the item, what it costs, Proceed or Cancel. Holds the
 * click it was asked about, so whichever way the item was being taken goes ahead as it was made.
 */
final class TakeConfirmation {

    /** The click being asked about, as {@code slotClicked} got it. */
    record Click(int slotId, int button, ClickType type) {}

    private static final int WIDTH = 160, HEIGHT = 64, PADDING = 8;
    private static final int BUTTON_WIDTH = 70, BUTTON_HEIGHT = 20, GAP = 4;
    /** Above the items and their prices. */
    private static final int Z = 400;

    private final Click click;
    private final ItemStack stack;
    private final Component cost;
    private final int price;
    private final int x;
    private final int y;
    private final Button proceed;
    private final Button cancel;

    /** Centred on {@code centerX}, its top at {@code y}. */
    TakeConfirmation(Click click, ItemStack stack, int price, Component cost, int centerX, int y,
                     Runnable onProceed, Runnable onCancel) {
        this.click = click;
        this.stack = stack.copy();
        this.price = price;
        this.cost = cost;
        this.x = centerX - WIDTH / 2;
        this.y = y;
        int buttonY = y + HEIGHT - PADDING - BUTTON_HEIGHT;
        this.proceed = Button.builder(CommonComponents.GUI_PROCEED, b -> onProceed.run())
            .bounds(x + PADDING, buttonY, BUTTON_WIDTH, BUTTON_HEIGHT).build();
        this.cancel = Button.builder(CommonComponents.GUI_CANCEL, b -> onCancel.run())
            .bounds(x + PADDING + BUTTON_WIDTH + GAP, buttonY, BUTTON_WIDTH, BUTTON_HEIGHT).build();
    }

    Click click() {
        return click;
    }

    /** Whether the slot still holds what was asked about, at the price that was shown. */
    boolean stillAsks(ItemStack now, int priceNow) {
        return price == priceNow && ItemStack.matches(stack, now);
    }

    void mouseClicked(double mouseX, double mouseY, int button) {
        if (!proceed.mouseClicked(mouseX, mouseY, button)) cancel.mouseClicked(mouseX, mouseY, button);
    }

    void render(GuiGraphics graphics, Font font, int mouseX, int mouseY, float partialTick, int costColour) {
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, Z);
        TooltipRenderUtil.renderTooltipBackground(graphics, x, y, WIDTH, HEIGHT, 0);
        graphics.renderItem(stack, x + PADDING, y + PADDING);
        int textX = x + PADDING + 20;
        String name = font.plainSubstrByWidth(stack.getHoverName().getString(), WIDTH - 2 * PADDING - 20);
        graphics.drawString(font, name, textX, y + PADDING - 1, 0xFFFFFF);
        graphics.drawString(font, cost, textX, y + PADDING + 10, costColour);
        proceed.render(graphics, mouseX, mouseY, partialTick);
        cancel.render(graphics, mouseX, mouseY, partialTick);
        graphics.pose().popPose();
    }
}

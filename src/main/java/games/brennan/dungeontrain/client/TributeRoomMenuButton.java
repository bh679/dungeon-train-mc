package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.registry.ModBlocks;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * The title screen's way straight into the tribute room: a square button wearing the Dungeon Chest, in the square
 * the world-list cog takes while Shift is held. Shown only when {@link TributeRoomMenuAccess} says so.
 */
final class TributeRoomMenuButton extends Button {

    private static final Component LABEL = Component.translatable("gui.dungeontrain.tribute_room.menu_button");
    /** An item draws 16 pixels square. */
    private static final int ICON_SIZE = 16;

    private final ItemStack icon = new ItemStack(ModBlocks.DUNGEON_CHEST_ITEM.get());

    TributeRoomMenuButton(int x, int y, int size, OnPress onPress) {
        super(x, y, size, size, LABEL, onPress, DEFAULT_NARRATION);
        setTooltip(Tooltip.create(LABEL));
    }

    /** No label: the message is for narration and the tooltip, and a 20 pixel square has no room for a word. */
    @Override
    public void renderString(GuiGraphics guiGraphics, Font font, int color) {
        // Intentionally blank.
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderWidget(g, mouseX, mouseY, partialTick);
        g.renderItem(icon, getX() + (getWidth() - ICON_SIZE) / 2, getY() + (getHeight() - ICON_SIZE) / 2);
    }
}

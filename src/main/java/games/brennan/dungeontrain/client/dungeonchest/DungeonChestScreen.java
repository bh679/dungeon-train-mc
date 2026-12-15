package games.brennan.dungeontrain.client.dungeonchest;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestMenu;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestSlots;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * The Dungeon Chest screen: the chest's row of nine fixed slots (armour, two weapons, three tools), then a
 * slot per key and the emerald slot, then the player inventory.
 *
 * <p>The emerald slot is a normal slot whose stack has no limit; only its count is drawn short (1.2k).</p>
 */
public class DungeonChestScreen extends AbstractContainerScreen<DungeonChestMenu> {

    private static final ResourceLocation TEXTURE =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "textures/gui/container/dungeon_chest.png");

    public DungeonChestScreen(DungeonChestMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageHeight = DungeonChestMenu.IMAGE_HEIGHT;
        inventoryLabelY = imageHeight - 94;
    }

    /** The emerald slot's count in short form, since its stack can hold far more than a stack. */
    @Override
    protected void renderSlotContents(GuiGraphics graphics, ItemStack stack, Slot slot, @Nullable String countString) {
        String count = countString;
        if (count == null && DungeonChestMenu.isEmeraldSlot(slot) && stack.getCount() > 1) {
            count = shortCount(stack.getCount());
        }
        super.renderSlotContents(graphics, stack, slot, count);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
    }

    /** An item's own tooltip, or on an empty chest slot a short label of what goes there. */
    @Override
    protected void renderTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        super.renderTooltip(graphics, mouseX, mouseY);
        if (hoveredSlot == null || hoveredSlot.hasItem() || !menu.getCarried().isEmpty()) return;
        String label = emptySlotLabel(hoveredSlot);
        if (label != null) graphics.renderTooltip(font, Component.translatable(label), mouseX, mouseY);
    }

    /** The label's lang key for a chest slot, or null for the player's own slots. */
    @Nullable
    private static String emptySlotLabel(Slot slot) {
        if (DungeonChestMenu.isEmeraldSlot(slot)) return DungeonChestSlots.EMERALD_LABEL_KEY;
        return slot.index < DungeonChestSlots.SIZE ? DungeonChestSlots.labelKey(DungeonChestSlots.kind(slot.index)) : null;
    }

    /** The count as it fits on a slot: 999, then 1.2k, 12k, 1.2M. */
    static String shortCount(long count) {
        if (count < 1000) return Long.toString(count);
        if (count < 10_000) return String.format(java.util.Locale.ROOT, "%.1fk", count / 1000.0).replace(".0k", "k");
        if (count < 1_000_000) return count / 1000 + "k";
        if (count < 10_000_000) return String.format(java.util.Locale.ROOT, "%.1fM", count / 1_000_000.0).replace(".0M", "M");
        return count / 1_000_000 + "M";
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        graphics.blit(TEXTURE, leftPos, topPos, 0, 0, imageWidth, imageHeight);
    }
}

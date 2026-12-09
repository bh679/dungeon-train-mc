package games.brennan.dungeontrain.client.dungeonchest;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestEmeralds;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestMenu;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestSlots;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.text.NumberFormat;
import java.util.List;

/**
 * The Dungeon Chest screen: the chest's row of nine fixed slots (armour, two weapons, three tools), then a
 * slot per key, the emerald slot and Swap, then the player inventory.
 *
 * <p>The emerald slot is drawn here, not a vanilla slot, because it holds a count with no limit. Its clicks
 * go to the server as menu-button clicks ({@link DungeonChestMenu#clickMenuButton}): holding emeralds banks
 * them; otherwise a click takes one onto the cursor, a shift-click a stack into the inventory, and a
 * shift-double-click as many stacks as fit.</p>
 */
public class DungeonChestScreen extends AbstractContainerScreen<DungeonChestMenu> {

    private static final ResourceLocation TEXTURE =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "textures/gui/container/dungeon_chest.png");

    /** Swap fills the row to the right of the emerald slot. */
    private static final int SWAP_X = 96, SWAP_Y = DungeonChestMenu.KEY_Y - 1, SWAP_W = 72, SWAP_H = 18;
    private static final ItemStack EMERALD = new ItemStack(Items.EMERALD);
    private static final int GHOST_COLOUR = 0x808B8B8B;
    private static final int HIGHLIGHT_COLOUR = 0x80FFFFFF;
    /** Two shift-clicks on the emerald slot this close together (ms) make a shift-double-click. */
    private static final long DOUBLE_CLICK_MS = 250;
    private static final String KEY_PREFIX = "gui.dungeontrain.dungeon_chest.";

    /** The faded key each empty key slot shows, in slot order. */
    private final List<ItemStack> keyIcons = DungeonChestSlots.KEY_IDS.stream()
        .map(id -> new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(id))))
        .toList();
    private long lastEmeraldShiftClick;

    public DungeonChestScreen(DungeonChestMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageHeight = DungeonChestMenu.IMAGE_HEIGHT;
        inventoryLabelY = imageHeight - 94;
    }

    @Override
    protected void init() {
        super.init();
        addRenderableWidget(Button.builder(Component.translatable(KEY_PREFIX + "swap"), b -> press(DungeonChestMenu.BUTTON_SWAP))
            .bounds(leftPos + SWAP_X, topPos + SWAP_Y, SWAP_W, SWAP_H)
            .tooltip(Tooltip.create(Component.translatable(KEY_PREFIX + "swap.tooltip")))
            .build());
    }

    private void press(int buttonId) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, buttonId);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (overEmeralds(mouseX, mouseY) && (button == 0 || button == 1)) {
            press(emeraldClick());
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /** Which emerald click this is: bank what's held, or take one, a stack, or all that fit. */
    private int emeraldClick() {
        if (DungeonChestEmeralds.banks(menu.getCarried())) return DungeonChestMenu.EMERALD_DEPOSIT;
        if (!Screen.hasShiftDown()) return DungeonChestMenu.EMERALD_TAKE_ONE;
        long now = Util.getMillis();
        boolean twice = now - lastEmeraldShiftClick < DOUBLE_CLICK_MS;
        lastEmeraldShiftClick = twice ? 0 : now;
        return twice ? DungeonChestMenu.EMERALD_TAKE_ALL : DungeonChestMenu.EMERALD_TAKE_STACK;
    }

    private boolean overEmeralds(double mouseX, double mouseY) {
        double x = mouseX - leftPos - DungeonChestMenu.EMERALD_X, y = mouseY - topPos - DungeonChestMenu.EMERALD_Y;
        return x >= -1 && x < 17 && y >= -1 && y < 17;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        renderEmeralds(graphics, mouseX, mouseY);
        renderTooltip(graphics, mouseX, mouseY);
    }

    /** The emerald slot: an emerald with the banked count, or a faded one when there are none. */
    private void renderEmeralds(GuiGraphics graphics, int mouseX, int mouseY) {
        int x = leftPos + DungeonChestMenu.EMERALD_X, y = topPos + DungeonChestMenu.EMERALD_Y;
        long count = menu.emeralds();
        graphics.renderFakeItem(EMERALD, x, y);
        if (count <= 0) {
            graphics.fill(RenderType.guiGhostRecipeOverlay(), x, y, x + 16, y + 16, GHOST_COLOUR);
        } else if (count > 1) {
            graphics.renderItemDecorations(font, EMERALD, x, y, shortCount(count));
        }
        if (overEmeralds(mouseX, mouseY)) {
            graphics.fillGradient(RenderType.guiOverlay(), x, y, x + 16, y + 16, HIGHLIGHT_COLOUR, HIGHLIGHT_COLOUR, 0);
            if (menu.getCarried().isEmpty()) {
                graphics.renderComponentTooltip(font, List.of(
                    Component.translatable(KEY_PREFIX + "emeralds", NumberFormat.getIntegerInstance().format(count)),
                    Component.translatable(KEY_PREFIX + "emeralds.hint").withStyle(net.minecraft.ChatFormatting.GRAY)),
                    mouseX, mouseY);
            }
        }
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
        for (int k = 0; k < keyIcons.size(); k++) {
            if (!menu.getSlot(DungeonChestSlots.FIRST_KEY_SLOT + k).getItem().isEmpty()) continue;
            // An empty key slot shows its key faded, the way the recipe book shows a ghost item.
            int x = leftPos + DungeonChestMenu.KEY_X + k * 18, y = topPos + DungeonChestMenu.KEY_Y;
            graphics.renderFakeItem(keyIcons.get(k), x, y);
            graphics.fill(RenderType.guiGhostRecipeOverlay(), x, y, x + 16, y + 16, GHOST_COLOUR);
        }
    }
}

package games.brennan.dungeontrain.client.dungeonchest;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestMenu;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestSlots;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The Dungeon Chest screen: the chest's row of nine fixed slots (armour, two weapons, three tools), then
 * the key slot beside the Take all, Store all and Swap buttons, then the player inventory. The buttons
 * are vanilla menu-button clicks, handled by {@link DungeonChestMenu#clickMenuButton}.
 */
public class DungeonChestScreen extends AbstractContainerScreen<DungeonChestMenu> {

    private static final ResourceLocation TEXTURE =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "textures/gui/container/dungeon_chest.png");

    /** The three buttons share the key slot's row, to its right. */
    private static final int BUTTON_X = 30, BUTTON_Y = DungeonChestMenu.KEY_Y - 1;
    private static final int BUTTON_W = 44, BUTTON_H = 18, BUTTON_GAP = 2;
    private static final ItemStack KEY_ICON = new ItemStack(Items.TRIAL_KEY);
    private static final int GHOST_COLOUR = 0x808B8B8B;
    private static final String KEY_PREFIX = "gui.dungeontrain.dungeon_chest.";

    public DungeonChestScreen(DungeonChestMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageHeight = DungeonChestMenu.IMAGE_HEIGHT;
        inventoryLabelY = imageHeight - 94;
    }

    @Override
    protected void init() {
        super.init();
        addButton(0, DungeonChestMenu.BUTTON_TAKE_ALL, "take_all");
        addButton(1, DungeonChestMenu.BUTTON_STORE_ALL, "store_all");
        addButton(2, DungeonChestMenu.BUTTON_SWAP, "swap");
    }

    private void addButton(int position, int buttonId, String key) {
        int x = leftPos + BUTTON_X + position * (BUTTON_W + BUTTON_GAP);
        addRenderableWidget(Button.builder(Component.translatable(KEY_PREFIX + key), b -> press(buttonId))
            .bounds(x, topPos + BUTTON_Y, BUTTON_W, BUTTON_H)
            .tooltip(Tooltip.create(Component.translatable(KEY_PREFIX + key + ".tooltip")))
            .build());
    }

    private void press(int buttonId) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, buttonId);
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        graphics.blit(TEXTURE, leftPos, topPos, 0, 0, imageWidth, imageHeight);
        if (menu.getSlot(DungeonChestSlots.KEY_SLOT).getItem().isEmpty()) {
            // An empty key slot shows a faded trial key, the way the recipe book shows a ghost item.
            int x = leftPos + DungeonChestMenu.KEY_X, y = topPos + DungeonChestMenu.KEY_Y;
            graphics.renderFakeItem(KEY_ICON, x, y);
            graphics.fill(RenderType.guiGhostRecipeOverlay(), x, y, x + 16, y + 16, GHOST_COLOUR);
        }
    }
}

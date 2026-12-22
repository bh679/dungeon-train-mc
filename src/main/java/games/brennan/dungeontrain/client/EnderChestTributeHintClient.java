package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.DungeonTrain;
import com.mojang.datafixers.util.Either;
import games.brennan.dungeontrain.client.tooltip.PrefabIconsTooltipData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * The "?" at the end of the Ender Chest's title row, for a player whose old Ender Chest contents are in their
 * Tribute Chest ({@code tribute.EnderChestTributeHint} says which menu). Shown only while the chest is
 * empty; hovering it says where the contents went and shows what the Tribute Chest holds.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class EnderChestTributeHintClient {

    public static final String KEY = "container.dungeontrain.enderchest.tribute_hint";

    /** Gap between the title and the "?"; its row matches the Tribute Chest's ({@link TributeChestHelpEvents#ROW_Y}). */
    private static final int GAP_AFTER_TITLE = 3;
    /** Vanilla's chest title x ({@code titleLabelX}), which is protected. */
    private static final int TITLE_X = 8;
    private static final int TOOLTIP_WIDTH = 170;
    /** Above the panel and its items; tooltips draw higher still. */
    private static final int Z = 200;

    /** The menu the server said may show it, or -1. */
    private static int containerId = -1;
    /** What the Tribute Chest holds, from the same packet. */
    private static List<ItemStack> tributeItems = List.of();

    private EnderChestTributeHintClient() {}

    public static void show(int menuContainerId, List<ItemStack> items) {
        containerId = menuContainerId;
        tributeItems = List.copyOf(items);
    }

    /** Whether every one of {@code stacks} is empty. */
    static boolean allEmpty(List<ItemStack> stacks) {
        return stacks.stream().allMatch(ItemStack::isEmpty);
    }

    @SubscribeEvent
    public static void onRender(ScreenEvent.Render.Post event) {
        if (containerId < 0 || !(event.getScreen() instanceof AbstractContainerScreen<?> screen)) return;
        if (screen.getMenu().containerId != containerId || !(screen.getMenu() instanceof ChestMenu chest)) return;
        if (!allEmpty(chestStacks(chest))) return;
        draw(event.getGuiGraphics(), screen, event.getMouseX(), event.getMouseY());
    }

    @SubscribeEvent
    public static void onClosing(ScreenEvent.Closing event) {
        if (event.getScreen() instanceof AbstractContainerScreen<?> screen && screen.getMenu().containerId == containerId) {
            containerId = -1;
        }
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        containerId = -1;
    }

    private static List<ItemStack> chestStacks(ChestMenu chest) {
        int count = chest.getRowCount() * 9;
        List<ItemStack> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) out.add(chest.getSlot(i).getItem());
        return out;
    }

    private static void draw(GuiGraphics graphics, AbstractContainerScreen<?> screen, int mouseX, int mouseY) {
        Font font = Minecraft.getInstance().font;
        int size = TributeChestHelpButton.SIZE;
        // Right after the title, not at the row's end: Nemo's Inventory Sorting puts its buttons there.
        int x = screen.getGuiLeft() + TITLE_X + font.width(screen.getTitle()) + GAP_AFTER_TITLE;
        int y = screen.getGuiTop() + TributeChestHelpEvents.ROW_Y;
        boolean hovered = mouseX >= x && mouseX < x + size && mouseY >= y && mouseY < y + size;
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, Z);
        TributeChestHelpButton.draw(graphics, x, y, false, hovered);
        graphics.pose().popPose();
        if (hovered) {
            graphics.renderComponentTooltipFromElements(font, tooltip(font), mouseX, mouseY, ItemStack.EMPTY);
        }
    }

    /** The tip, wrapped, then the Tribute Chest's items as a grid of icons with their counts. */
    private static List<Either<FormattedText, TooltipComponent>> tooltip(Font font) {
        List<Either<FormattedText, TooltipComponent>> out = new ArrayList<>();
        for (FormattedText line : font.getSplitter().splitLines(Component.translatable(KEY), TOOLTIP_WIDTH, Style.EMPTY)) {
            out.add(Either.left(line));
        }
        if (!tributeItems.isEmpty()) out.add(Either.right(new PrefabIconsTooltipData(tributeItems, tributeItems.size())));
        return out;
    }
}

package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestMenu;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.Difficulty;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.Slot;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ContainerScreenEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * The note above an empty Dungeon Chest or Tribute Chest whose items are on another difficulty
 * ({@code tribute.OtherDifficultyChestHint} says which menu and which difficulties): each difficulty has its
 * own chest, so nothing was lost. Gone as soon as the chest holds something.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class OtherDifficultyChestHintClient {

    public static final String SEPARATE = "gui.dungeontrain.other_difficulty_chest.separate";
    public static final String ITEMS_ON = "gui.dungeontrain.other_difficulty_chest.items_on";

    /**
     * The text's widest line. Wider than the chest's window, which is all English needs, so the longest language
     * keeps to three lines: a fourth would cover the title in the smallest window (320 by 240).
     */
    private static final int TEXT_WIDTH = 280;
    private static final int LINE_HEIGHT = 10;
    /** Vanilla's tooltip frame reaches this far out from its text. */
    private static final int FRAME = 4;
    private static final int GAP = 3;
    private static final int WHITE = 0xFFFFFFFF;

    /** The menu the server named, or -1, and what it said of it. */
    private static int containerId = -1;
    private static List<Difficulty> difficulties = List.of();

    private OtherDifficultyChestHintClient() {}

    public static void show(int menuContainerId, List<Difficulty> holding) {
        containerId = menuContainerId;
        difficulties = List.copyOf(holding);
    }

    /** With the window's background, so items and tooltips draw over it. Container screens fire no other such event. */
    @SubscribeEvent
    public static void onRenderBackground(ContainerScreenEvent.Render.Background event) {
        if (containerId < 0) return;
        AbstractContainerScreen<?> screen = event.getContainerScreen();
        if (screen.getMenu().containerId != containerId || !isEmpty(screen.getMenu())) return;
        draw(event.getGuiGraphics(), screen);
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

    /** Whether the chest's own slots, the player's aside, are all empty. False for any other menu. */
    private static boolean isEmpty(AbstractContainerMenu menu) {
        if (menu instanceof ChestMenu chest) {
            return chest.slots.subList(0, chest.getRowCount() * 9).stream().noneMatch(Slot::hasItem);
        }
        return menu instanceof DungeonChestMenu && menu.slots.stream()
            .filter(slot -> DungeonChestMenu.isEmeraldSlot(slot) || DungeonChestMenu.chestSlot(slot) >= 0)
            .noneMatch(Slot::hasItem);
    }

    private static void draw(GuiGraphics graphics, AbstractContainerScreen<?> screen) {
        Font font = Minecraft.getInstance().font;
        List<FormattedCharSequence> lines = new ArrayList<>(font.split(Component.translatable(SEPARATE), TEXT_WIDTH));
        lines.addAll(font.split(Component.translatable(ITEMS_ON, names(difficulties)), TEXT_WIDTH));
        int width = lines.stream().mapToInt(font::width).max().orElse(0);
        int height = lines.size() * LINE_HEIGHT - 2;
        int x = screen.getGuiLeft() + (screen.getXSize() - width) / 2;
        int y = Math.max(FRAME, screen.getGuiTop() - GAP - FRAME - height);
        graphics.drawManaged(() -> TooltipRenderUtil.renderTooltipBackground(graphics, x, y, width, height, 0));
        for (int i = 0; i < lines.size(); i++) {
            graphics.drawString(font, lines.get(i), x, y + i * LINE_HEIGHT, WHITE);
        }
    }

    /** The difficulties' own names, in yellow: "Easy, Normal". */
    private static Component names(List<Difficulty> holding) {
        return ComponentUtils.formatList(holding, d -> d.getDisplayName().copy().withStyle(ChatFormatting.YELLOW));
    }
}

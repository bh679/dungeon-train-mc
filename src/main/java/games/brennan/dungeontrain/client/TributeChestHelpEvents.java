package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.block.tribute.TributeChestBlock;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

/**
 * Puts a {@link TributeChestHelpButton} in the Tribute Chest screen's title row, at its right end.
 *
 * <p>The chest borrows vanilla's 3-row chest screen ({@code tribute.TributeChestMenu}), so the screen is
 * told apart by its title: the chest's own translation key ({@link TributeChestBlock#TITLE}). Any other
 * chest, or a mod that retitles the screen, gets no button.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class TributeChestHelpEvents {

    /** Where the "?" sits in the window: the last of a row of six, after Nemo's Inventory Sorting's five. */
    static final int HELP_X = 154;
    static final int ROW_Y = 5;

    /**
     * Nemo's Inventory Sorting's buttons over a chest's slots, by class simple name, with their window x as
     * Nemo ships them and on this screen. Nemo spaces them 18 apart, which puts Sort Z-A under the "?";
     * here they close up to 14 apart, so all six fit right of the title.
     */
    enum NemoButton {
        DropAllButton(82, 84),
        MoveAllButton(100, 98),
        MoveSameButton(118, 112),
        SortAlphabeticallyButton(136, 126),
        SortAlphabeticallyDescendingButton(154, 140);

        final int shippedX;
        final int shownX;

        NemoButton(int shippedX, int shownX) {
            this.shippedX = shippedX;
            this.shownX = shownX;
        }
    }

    private TributeChestHelpEvents() {
    }

    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof ContainerScreen screen)) return;
        if (!isTributeChestTitle(screen.getTitle())) return;
        event.addListener(new TributeChestHelpButton(screen.getGuiLeft() + HELP_X, screen.getGuiTop() + ROW_Y));
    }

    /**
     * The screen x for Nemo's button of class {@code simpleName}, drawn at screen {@code (x, y)}; {@code x}
     * itself on any other screen.
     */
    public static int nemoX(Screen current, String simpleName, int x, int y) {
        if (!(current instanceof ContainerScreen screen) || !isTributeChestTitle(screen.getTitle())) return x;
        int left = screen.getGuiLeft();
        return left + nemoWindowX(simpleName, x - left, y - screen.getGuiTop());
    }

    /**
     * {@link #nemoX} in window coordinates. A button away from Nemo's own spot (moved in Nemo's config, or
     * the second row over the player's inventory) keeps its place.
     */
    static int nemoWindowX(String simpleName, int x, int y) {
        if (y != ROW_Y) return x;
        for (NemoButton button : NemoButton.values()) {
            if (button.name().equals(simpleName) && button.shippedX == x) return button.shownX;
        }
        return x;
    }

    /** Whether {@code title} is the Tribute Chest's own screen title. */
    static boolean isTributeChestTitle(Component title) {
        return title != null
            && title.getContents() instanceof TranslatableContents translatable
            && TributeChestBlock.TITLE.equals(translatable.getKey());
    }
}

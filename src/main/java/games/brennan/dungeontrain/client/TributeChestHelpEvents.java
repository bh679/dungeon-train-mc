package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.block.tribute.TributeChestBlock;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

/**
 * Puts a {@link TributeChestHelpButton} in the Tribute Chest screen's title row, at its right edge.
 *
 * <p>The chest borrows vanilla's 3-row chest screen ({@code tribute.TributeChestMenu}), so the screen is
 * told apart by its title: the chest's own translation key ({@link TributeChestBlock#TITLE}). Any other
 * chest, or a mod that retitles the screen, gets no button.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class TributeChestHelpEvents {

    /** Vanilla's title row: the label sits 6px down, 8px in from the frame's edges. */
    private static final int TOP = 3;
    private static final int RIGHT_INSET = 7;

    private TributeChestHelpEvents() {
    }

    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof ContainerScreen screen)) return;
        if (!isTributeChestTitle(screen.getTitle())) return;
        int x = screen.getGuiLeft() + screen.getXSize() - RIGHT_INSET - TributeChestHelpButton.SIZE;
        int y = screen.getGuiTop() + TOP;
        event.addListener(new TributeChestHelpButton(x, y));
    }

    /** Whether {@code title} is the Tribute Chest's own screen title. */
    static boolean isTributeChestTitle(Component title) {
        return title != null
            && title.getContents() instanceof TranslatableContents translatable
            && TributeChestBlock.TITLE.equals(translatable.getKey());
    }
}

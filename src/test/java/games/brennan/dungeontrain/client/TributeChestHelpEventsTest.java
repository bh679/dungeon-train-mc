package games.brennan.dungeontrain.client;

import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TributeChestHelpEventsTest {

    @Test
    void theTributeChestsTitleGetsTheButton() {
        assertTrue(TributeChestHelpEvents.isTributeChestTitle(Component.translatable("container.dungeontrain.tribute_chest")));
    }

    @Test
    void otherChestsDoNot() {
        assertFalse(TributeChestHelpEvents.isTributeChestTitle(Component.translatable("container.chest")));
        assertFalse(TributeChestHelpEvents.isTributeChestTitle(Component.translatable("container.enderchest")));
        assertFalse(TributeChestHelpEvents.isTributeChestTitle(Component.literal("Tribute Chest")));
        assertFalse(TributeChestHelpEvents.isTributeChestTitle(null));
    }

    @Test
    void theSixButtonsSitInOneEvenRow() {
        int x = TributeChestHelpEvents.HELP_X;
        TributeChestHelpEvents.NemoButton[] buttons = TributeChestHelpEvents.NemoButton.values();
        for (int i = buttons.length - 1; i >= 0; i--) {
            assertEquals(x - TributeChestHelpButton.SIZE - 3, buttons[i].shownX, buttons[i].name());
            x = buttons[i].shownX;
        }
    }

    @Test
    void nemosButtonsMoveFromTheirOwnSpotsOnly() {
        assertEquals(140, TributeChestHelpEvents.nemoWindowX("SortAlphabeticallyDescendingButton", 154, 5));
        assertEquals(84, TributeChestHelpEvents.nemoWindowX("DropAllButton", 82, 5));
        // Moved in Nemo's config, the row over the player's inventory, and a button Nemo might add.
        assertEquals(60, TributeChestHelpEvents.nemoWindowX("DropAllButton", 60, 5));
        assertEquals(154, TributeChestHelpEvents.nemoWindowX("SortAlphabeticallyDescendingButton", 154, 72));
        assertEquals(154, TributeChestHelpEvents.nemoWindowX("SomeNewButton", 154, 5));
    }
}

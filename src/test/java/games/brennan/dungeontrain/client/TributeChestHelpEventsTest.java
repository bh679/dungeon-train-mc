package games.brennan.dungeontrain.client;

import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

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
}

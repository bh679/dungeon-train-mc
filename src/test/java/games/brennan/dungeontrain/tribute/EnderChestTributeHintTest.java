package games.brennan.dungeontrain.tribute;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** When an Ender Chest may show where its old contents went. */
class EnderChestTributeHintTest {

    @Test
    @DisplayName("Only for a player from before perks, on a legit run, with something in the Tribute Chest")
    void shouldSend() {
        assertTrue(EnderChestTributeHint.shouldSend(true, true, true));
        assertFalse(EnderChestTributeHint.shouldSend(false, true, true), "Free Play or perks off");
        assertFalse(EnderChestTributeHint.shouldSend(true, false, true), "new player");
        assertFalse(EnderChestTributeHint.shouldSend(true, true, false), "empty Tribute Chest");
    }
}

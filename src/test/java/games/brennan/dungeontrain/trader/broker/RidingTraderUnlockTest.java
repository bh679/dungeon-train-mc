package games.brennan.dungeontrain.trader.broker;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The rule behind {@link RidingTraderUnlock}: no Riding Trader until someone has reached the End. */
class RidingTraderUnlockTest {

    @Test
    @DisplayName("nobody has reached the End: no trader")
    void lockedWithholds() {
        assertFalse(RidingTraderUnlock.allowed(false, false));
    }

    @Test
    @DisplayName("someone has reached the End: traders roll")
    void unlockedAllows() {
        assertTrue(RidingTraderUnlock.allowed(true, false));
    }

    @Test
    @DisplayName("editor previews and test stamps always place their trader")
    void editorAndTestExempt() {
        assertTrue(RidingTraderUnlock.allowed(false, true));
        assertTrue(RidingTraderUnlock.allowed(true, true));
    }

    @Test
    @DisplayName("unlocks on the End-islands journey advancement")
    void unlockAdvancementId() {
        assertEquals("dungeontrain:dungeon_train/reached_end_islands", RidingTraderUnlock.UNLOCK.toString());
    }
}

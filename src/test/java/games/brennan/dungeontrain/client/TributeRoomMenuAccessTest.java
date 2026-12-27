package games.brennan.dungeontrain.client;

import net.minecraft.world.Difficulty;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** When the title screen offers the way straight into the tribute room. */
final class TributeRoomMenuAccessTest {

    @Test
    @DisplayName("Offered to a player with a saved room and no run waiting")
    void offered() {
        assertTrue(TributeRoomMenuAccess.shows(true, true, false));
    }

    @Test
    @DisplayName("Never to a player without a saved room: a first visit does not start at the menu")
    void firstTime() {
        assertFalse(TributeRoomMenuAccess.shows(true, false, false));
    }

    @Test
    @DisplayName("Never while New World reads Reboard")
    void reboarding() {
        assertFalse(TributeRoomMenuAccess.shows(true, true, true));
    }

    @Test
    @DisplayName("Never while perks are off")
    void perksOff() {
        assertFalse(TributeRoomMenuAccess.shows(false, true, false));
    }

    @Test
    @DisplayName("The room asked about is the next run's: its difficulty's, or Free Play's")
    void roomKey() {
        assertEquals("hard", TributeRoomMenuAccess.nextRoomKey(false, Difficulty.HARD));
        assertEquals("normal", TributeRoomMenuAccess.nextRoomKey(false, Difficulty.NORMAL));
        assertEquals("freeplay", TributeRoomMenuAccess.nextRoomKey(true, Difficulty.HARD));
    }
}

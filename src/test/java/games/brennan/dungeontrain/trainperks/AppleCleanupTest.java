package games.brennan.dungeontrain.trainperks;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AppleCleanupTest {

    @Test
    @DisplayName("apples hide only when everyone online is alive and nobody needs one")
    void modeRules() {
        assertEquals(AppleCleanup.Mode.HIDE, AppleCleanup.mode(true, 2, false, false));
        assertEquals(AppleCleanup.Mode.RESTORE, AppleCleanup.mode(true, 2, false, true));
        assertEquals(AppleCleanup.Mode.RESTORE, AppleCleanup.mode(true, 2, true, true));
        assertEquals(AppleCleanup.Mode.IDLE, AppleCleanup.mode(true, 2, true, false), "someone between lives");
        assertEquals(AppleCleanup.Mode.IDLE, AppleCleanup.mode(true, 0, false, false), "nobody online");
        assertEquals(AppleCleanup.Mode.IDLE, AppleCleanup.mode(false, 1, false, false), "perks off");
    }

    @Test
    @DisplayName("a hidden apple goes back to its own slot, else the first free one, else stays hidden")
    void restoreSlot() {
        assertEquals(3, AppleCleanup.restoreSlot(3, new boolean[] {true, true, true, true}));
        assertEquals(1, AppleCleanup.restoreSlot(3, new boolean[] {false, true, true, false}));
        assertEquals(-1, AppleCleanup.restoreSlot(0, new boolean[] {false, false}));
        assertEquals(0, AppleCleanup.restoreSlot(7, new boolean[] {true}), "slot out of range: first free");
        assertEquals(-1, AppleCleanup.restoreSlot(0, new boolean[] {false}), "a pot holding loot keeps it");
    }
}

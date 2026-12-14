package games.brennan.dungeontrain.client.perks;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** When the first apple's point holds the menu and sky open. */
class FirstPerkLockTest {

    private static PerkMenuSnapshot snap(Map<String, Integer> unlocks, Map<String, Integer> active, int activePoints) {
        return new PerkMenuSnapshot(unlocks, active, 0, activePoints);
    }

    @Test
    @DisplayName("a point to spend and a perk to take it: held open")
    void holdsWithPointAndUnlock() {
        assertTrue(FirstPerkLock.applies(snap(Map.of("tank_health", 1), Map.of(), 1)));
    }

    @Test
    @DisplayName("nothing unlocked yet: the point can't go anywhere, so it closes as ever")
    void noUnlockNoLock() {
        assertFalse(FirstPerkLock.applies(snap(Map.of(), Map.of(), 1)));
    }

    @Test
    @DisplayName("no point to spend: no lock")
    void noPointNoLock() {
        assertFalse(FirstPerkLock.applies(snap(Map.of("tank_health", 1), Map.of(), 0)));
    }

    @Test
    @DisplayName("a point already in a perk: no lock")
    void alreadySpentNoLock() {
        assertFalse(FirstPerkLock.applies(snap(Map.of("tank_health", 1), Map.of("tank_health", 1), 5)));
    }
}

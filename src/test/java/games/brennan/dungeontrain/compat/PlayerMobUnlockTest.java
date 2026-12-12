package games.brennan.dungeontrain.compat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerMobUnlockTest {

    @Test
    void lockedForANewPlayerBelowLevelOne() {
        assertFalse(PlayerMobUnlock.isUnlocked(false, 0));
    }

    @Test
    void unlocksOnReachingLevelOne() {
        assertTrue(PlayerMobUnlock.isUnlocked(false, PlayerMobUnlock.UNLOCK_LEVEL));
        assertTrue(PlayerMobUnlock.isUnlocked(false, 5));
    }

    @Test
    void anEarlierUnlockCarriesIntoANewLifeAtLevelZero() {
        assertTrue(PlayerMobUnlock.isUnlocked(true, 0));
    }
}

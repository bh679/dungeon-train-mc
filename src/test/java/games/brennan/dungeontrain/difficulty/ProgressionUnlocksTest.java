package games.brennan.dungeontrain.difficulty;

import games.brennan.dungeontrain.difficulty.ProgressionUnlocks.Unlock;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProgressionUnlocksTest {

    @Test
    void playerMobsLockedBelowLevelOneForANewPlayer() {
        assertFalse(ProgressionUnlocks.isUnlocked(false, 0, Unlock.PLAYER_MOBS));
        assertTrue(ProgressionUnlocks.isUnlocked(false, 1, Unlock.PLAYER_MOBS));
    }

    @Test
    void driftingLockedBelowLevelTwoForANewPlayer() {
        assertFalse(ProgressionUnlocks.isUnlocked(false, 0, Unlock.DRIFTING));
        assertFalse(ProgressionUnlocks.isUnlocked(false, 1, Unlock.DRIFTING));
        assertTrue(ProgressionUnlocks.isUnlocked(false, 2, Unlock.DRIFTING));
    }

    @Test
    void anEarlierUnlockCarriesIntoANewLifeAtLevelZero() {
        assertTrue(ProgressionUnlocks.isUnlocked(true, 0, Unlock.PLAYER_MOBS));
        assertTrue(ProgressionUnlocks.isUnlocked(true, 0, Unlock.DRIFTING));
    }
}

package games.brennan.dungeontrain.difficulty;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BabyZombiesTest {

    @Test
    void noBabiesBeforeTheStartLevel() {
        for (int level = 0; level < BabyZombies.START_LEVEL; level++) {
            assertEquals(0.0, BabyZombies.share(level), "level " + level);
        }
    }

    @Test
    void babiesClimbEveryLevelToTheVanillaRate() {
        for (int level = BabyZombies.START_LEVEL; level <= BabyZombies.FULL_LEVEL; level++) {
            assertTrue(BabyZombies.share(level) > BabyZombies.share(level - 1), "level " + level);
        }
        assertEquals(1.0, BabyZombies.share(BabyZombies.FULL_LEVEL));
        assertEquals(1.0, BabyZombies.share(500));
    }
}

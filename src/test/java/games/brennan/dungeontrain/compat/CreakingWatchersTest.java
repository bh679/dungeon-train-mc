package games.brennan.dungeontrain.compat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CreakingWatchersTest {

    @Test
    void dormantCreakingFreezesOnlyWithinTwelveBlocks() {
        assertTrue(CreakingWatchers.inFreezeRange(false, 11.9 * 11.9));
        assertFalse(CreakingWatchers.inFreezeRange(false, 12.0 * 12.0));
    }

    @Test
    void activeCreakingFreezesAtAnyRange() {
        assertTrue(CreakingWatchers.inFreezeRange(true, 11.9 * 11.9));
        assertTrue(CreakingWatchers.inFreezeRange(true, 20.0 * 20.0));
    }
}

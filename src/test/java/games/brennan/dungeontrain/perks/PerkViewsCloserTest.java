package games.brennan.dungeontrain.perks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PerkViewsCloserTest {

    @Test
    void closesOneAndAHalfSecondsAfterTheLastPoint() {
        assertEquals(1500, PerkViewsCloser.DELAY_MS);
        assertFalse(PerkViewsCloser.closeNow(1499, 1500, 0));
        assertTrue(PerkViewsCloser.closeNow(1500, 1500, 0));
    }

    @Test
    void aNewAppleKeepsThemOpen() {
        assertFalse(PerkViewsCloser.closeNow(9000, 1500, 1));
    }
}

package games.brennan.dungeontrain.client.enginestar;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EngineStarRiseTest {

    @Test
    void startsInTheWindowWithNothingSpreadOut() {
        EngineStarRise r = EngineStarRise.at(0);
        assertEquals(0.0, r.rise, 1e-9);
        assertEquals(0.0, r.bloom, 1e-9);
        assertFalse(r.settled);
    }

    @Test
    void theEngineRisesBeforeTheStarsSpread() {
        EngineStarRise early = EngineStarRise.at(EngineStarRise.BLOOM_FROM_MS - 1);
        assertTrue(early.rise > 0.5, "well on its way up");
        assertEquals(0.0, early.bloom, 1e-9, "stars not out yet");
        EngineStarRise risen = EngineStarRise.at(EngineStarRise.RISE_MS);
        assertEquals(1.0, risen.rise, 1e-9);
        assertTrue(risen.bloom > 0 && risen.bloom < 1, "spreading while it finishes rising");
    }

    @Test
    void bothGrowSteadilyThenSettle() {
        double lastRise = -1, lastBloom = -1;
        for (long ms = 0; ms < EngineStarRise.TOTAL_MS; ms += 50) {
            EngineStarRise r = EngineStarRise.at(ms);
            assertTrue(r.rise >= lastRise && r.bloom >= lastBloom, "never goes back at " + ms);
            lastRise = r.rise;
            lastBloom = r.bloom;
        }
        assertSame(EngineStarRise.SETTLED, EngineStarRise.at(EngineStarRise.TOTAL_MS));
        assertSame(EngineStarRise.SETTLED, EngineStarRise.at(60_000));
    }

    @Test
    void playsOnlyForAStarJustPutNearby() {
        assertTrue(EngineStarRise.plays(0, 3.0), "just placed in front");
        assertFalse(EngineStarRise.plays(EngineStarRise.FIRST_SEEN_MS + 1, 3.0), "loaded a while back");
        assertFalse(EngineStarRise.plays(0, EngineStarRise.NEAR + 1), "a far chunk loading in");
        assertFalse(EngineStarRise.plays(-1, 3.0), "no load time known");
    }

    @Test
    void easesOutFromStartToEnd() {
        assertEquals(0.0, EngineStarRise.easeOut(0), 1e-9);
        assertEquals(1.0, EngineStarRise.easeOut(1), 1e-9);
        assertTrue(EngineStarRise.easeOut(0.5) > 0.5, "fast first, slow into place");
    }
}

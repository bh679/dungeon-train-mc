package games.brennan.dungeontrain.ship.sable;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrainCrawlModeTest {

    @Test
    void aChoiceSavedBeforeFixedExistedReadsAsItWas() {
        assertEquals(TrainCrawlMode.ON, TrainCrawlMode.of(true, false));
        assertEquals(TrainCrawlMode.OFF, TrainCrawlMode.of(false, false));
    }

    @Test
    void fixedNeedsTheCrawlOnAsWell() {
        assertEquals(TrainCrawlMode.FIXED, TrainCrawlMode.of(true, true));
        assertEquals(TrainCrawlMode.OFF, TrainCrawlMode.of(false, true), "off wins over a stale fixed switch");
    }

    @Test
    void everyChoiceSurvivesTheNetwork() {
        for (TrainCrawlMode mode : TrainCrawlMode.values()) {
            assertEquals(mode, TrainCrawlMode.byId(mode.id()));
        }
    }

    @Test
    void anUnknownIdReadsAsTheDefault() {
        assertEquals(TrainCrawlMode.ON, TrainCrawlMode.byId(-1));
        assertEquals(TrainCrawlMode.ON, TrainCrawlMode.byId(99));
    }

    @Test
    void onlyOffKeepsThePlayerStanding() {
        assertTrue(TrainCrawlMode.ON.crawls());
        assertTrue(TrainCrawlMode.FIXED.crawls());
        assertFalse(TrainCrawlMode.OFF.crawls());
    }

    @Test
    void theOrderIsWhatTheSettingCyclesThrough() {
        assertEquals(java.util.List.of(TrainCrawlMode.ON, TrainCrawlMode.OFF, TrainCrawlMode.FIXED),
                java.util.List.of(TrainCrawlMode.values()));
    }
}

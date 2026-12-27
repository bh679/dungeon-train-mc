package games.brennan.dungeontrain.ship.sable;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecentKnockTest {

    @Test
    void aKnockCountsFromTheTickItLandsToTheEndOfTheWindow() {
        assertTrue(RecentKnock.counts(100, 100));
        assertTrue(RecentKnock.counts(100 + RecentKnock.WINDOW_TICKS, 100));
        assertFalse(RecentKnock.counts(101 + RecentKnock.WINDOW_TICKS, 100));
    }

    @Test
    void aSecondKnockStartsTheWindowAgain() {
        long second = 100 + RecentKnock.WINDOW_TICKS;
        assertTrue(RecentKnock.counts(second + RecentKnock.WINDOW_TICKS, second));
    }

    @Test
    void noKnockYetNeverCounts() {
        assertFalse(RecentKnock.counts(0, RecentKnock.NEVER));
        assertFalse(RecentKnock.counts(Long.MAX_VALUE / 4, RecentKnock.NEVER));
    }

    @Test
    void aStillPushIsNotAKnock() {
        assertFalse(RecentKnock.isKnock(0.0, 0.0, 0.0));
        assertFalse(RecentKnock.isKnock(0.005, 0.0, 0.005));
        assertTrue(RecentKnock.isKnock(0.0, 0.4, 0.0));
        assertTrue(RecentKnock.isKnock(-0.2, 0.0, 0.0));
    }
}

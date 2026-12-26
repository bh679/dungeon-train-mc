package games.brennan.dungeontrain.client.dhperf;

import games.brennan.dungeontrain.client.dhperf.DhPerformanceLadder.Sample;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DhPerformanceSamplerTest {

    private static final long MS = 1_000_000L;
    private static final long SECOND = 1_000 * MS;

    @Test
    void windowIsPlayedTimeAndReportsTheMedian() {
        DhPerformanceSampler sampler = new DhPerformanceSampler(2 * SECOND);
        for (int i = 0; i < 39; i++) sampler.frame(50 * MS);
        assertFalse(sampler.ready());
        sampler.frame(50 * MS);
        assertTrue(sampler.ready());
        Sample sample = sampler.drain(0);
        assertEquals(20.0, sample.medianFps(), 0.5);
        assertEquals(-1, sample.avgTickMs(), "no server ticks fed: a multiplayer guest");
        assertFalse(sampler.ready(), "the next window starts empty");
    }

    @Test
    void oneLongStallDoesNotMoveTheMedianAndLoadingFramesAreLeftOut() {
        DhPerformanceSampler sampler = new DhPerformanceSampler(SECOND);
        sampler.frame(5 * SECOND);                 // a loading stall: ignored entirely
        assertFalse(sampler.ready());
        for (int i = 0; i < 99; i++) sampler.frame(10 * MS);
        sampler.frame(900 * MS);
        assertTrue(sampler.ready());
        // The window keeps frame times in buckets, so the median reads to the nearest bucket.
        assertEquals(100.0, sampler.drain(0).medianFps(), 12.0);
    }

    @Test
    void slowWindowsAreCountedInARowAndResetByAGoodOne() {
        DhPerformanceSampler sampler = new DhPerformanceSampler(SECOND);
        assertEquals(1, window(sampler, 60).slowTickWindows());
        assertEquals(2, window(sampler, 60).slowTickWindows());
        assertEquals(0, window(sampler, 20).slowTickWindows());
        assertEquals(1, window(sampler, 60).slowTickWindows());
        sampler.reset();
        assertEquals(1, window(sampler, 60).slowTickWindows(), "a new world starts the run again");
    }

    @Test
    void restartThrowsTheWindowAway() {
        DhPerformanceSampler sampler = new DhPerformanceSampler(SECOND);
        for (int i = 0; i < 60; i++) sampler.frame(10 * MS);
        sampler.tick(80);
        sampler.restart();
        assertFalse(sampler.ready());
        for (int i = 0; i < 50; i++) sampler.frame(20 * MS);
        Sample sample = sampler.drain(0);
        assertEquals(50.0, sample.medianFps(), 1.0);
        assertEquals(-1, sample.avgTickMs());
    }

    private static Sample window(DhPerformanceSampler sampler, double tickMs) {
        for (int i = 0; i < 20; i++) {
            sampler.frame(50 * MS);
            sampler.tick(tickMs);
        }
        return sampler.drain(0);
    }
}

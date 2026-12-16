package games.brennan.dungeontrain.event;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StallClockTest {

    private static final long SAMPLE = 250;

    /** Samples like the watchdog does and returns the longest stretch without progress it saw. */
    private static long longestStall(StallClock clock, int tick, long[] loopsPerSample, boolean paused) {
        long longest = 0;
        long now = 0;
        for (long loops : loopsPerSample) {
            now += SAMPLE;
            longest = Math.max(longest, clock.stalledMs(now));
            if (clock.movedOn(tick, loops, paused)) clock.restart(tick, loops, now);
        }
        return longest;
    }

    @Test
    @DisplayName("a 16 s pause with the loop still turning is not a stall (Vividbite, 16 Dec 2026)")
    void pauseWithLoopTurning_isNotAStall() {
        long[] loops = new long[64];
        for (int i = 0; i < loops.length; i++) loops[i] = i * 5L;
        long longest = longestStall(new StallClock(0), 62_728, loops, true);
        assertTrue(longest < ServerStallWatchdog.STALL_LOG_MS, "longest=" + longest);
    }

    @Test
    @DisplayName("a 3 s block inside a longer pause reads as about 3 s, not the pause")
    void blockDuringPause_hasItsOwnLength() {
        long[] loops = new long[64];
        for (int i = 0; i < loops.length; i++) loops[i] = i < 20 ? i : i < 32 ? 19 : i;
        long longest = longestStall(new StallClock(0), 5, loops, true);
        assertTrue(longest >= 3_000 && longest <= 3_500, "longest=" + longest);
    }

    @Test
    @DisplayName("a stuck server still stalls for the whole time: neither counter moves")
    void stuckServer_stalls() {
        assertEquals(10_000, longestStall(new StallClock(0), 5, new long[41], false) , SAMPLE);
    }

    @Test
    @DisplayName("without the loop hook the tick count alone still counts as progress")
    void tickAlone_isProgress() {
        StallClock clock = new StallClock(0);
        clock.restart(7, 0, 100);
        assertFalse(clock.movedOn(7, 0, false));
        assertTrue(clock.movedOn(8, 0, false));
        assertEquals(7, clock.tick());
    }

    @Test
    @DisplayName("the paused mark lasts for the stretch and is cleared by the next")
    void pausedMark() {
        StallClock clock = new StallClock(0);
        clock.restart(1, 1, 0);
        assertEquals("", clock.suffix());
        clock.movedOn(1, 1, true);
        clock.movedOn(1, 1, false);
        assertEquals(" paused=true", clock.suffix());
        clock.restart(1, 2, 500);
        assertEquals("", clock.suffix());
    }
}

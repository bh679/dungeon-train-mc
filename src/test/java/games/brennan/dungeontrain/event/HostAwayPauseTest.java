package games.brennan.dungeontrain.event;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HostAwayPauseTest {

    @Test
    @DisplayName("the world is held on a tick no every-N-ticks job is keyed on")
    void quietTicks() {
        for (long period : new long[] {2, 5, 10, 20, 40, 100, 200, 600, 1200, 6000, 12000}) {
            for (long time = 1; time <= 24000; time++) {
                if (HostAwayPause.quietTick(time)) {
                    assertTrue(time % period != 0, "held at " + time + ", which a " + period + "-tick job runs on");
                }
            }
        }
        assertFalse(HostAwayPause.quietTick(0));
        assertFalse(HostAwayPause.quietTick(1200));
        assertTrue(HostAwayPause.quietTick(1201));
    }

    @Test
    @DisplayName("a quiet tick is never more than a few ticks away")
    void quietTickIsSoon() {
        int longestWait = 0;
        int wait = 0;
        for (long time = 1; time <= 100_000; time++) {
            if (HostAwayPause.quietTick(time)) {
                longestWait = Math.max(longestWait, wait);
                wait = 0;
            } else {
                wait++;
            }
        }
        assertTrue(longestWait <= 10, "longest wait " + longestWait);
    }

    @Test
    @DisplayName("a pause ends when the host or the last guest goes, or the world is unfrozen by hand")
    void endReasons() {
        assertNull(HostAwayPause.endReason(true, 2, true, true));
        assertNull(HostAwayPause.endReason(true, 3, false, false), "still waiting for a quiet tick");
        assertEquals("the host left", HostAwayPause.endReason(false, 2, true, true));
        assertEquals("the last guest left", HostAwayPause.endReason(true, 1, true, true));
        assertEquals("the last guest left", HostAwayPause.endReason(true, 1, false, false));
        assertEquals("the world was unfrozen by hand", HostAwayPause.endReason(true, 2, true, false));
    }
}

package games.brennan.dungeontrain.trader.broker;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntPredicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link BrokerStopPlan}: Brennan's "a broker at least every 100 carriages". */
final class BrokerStopPlanTest {

    private static final int RANGE = 10_000;

    private static List<Integer> stops(long seed, IntPredicate eligible) {
        List<Integer> out = new ArrayList<>();
        for (int i = -RANGE; i <= RANGE; i++) {
            if (BrokerStopPlan.isBrokerStop(seed, i, eligible)) out.add(i);
        }
        return out;
    }

    @Test
    @DisplayName("every gap between brokers is at most 100 carriages, both ways along the train")
    void gapsUnderLimit() {
        assertTrue(BrokerStopPlan.SPACING + BrokerStopPlan.JITTER + BrokerStopPlan.WINDOW <= BrokerStopPlan.MAX_GAP);
        for (long seed : new long[] {0L, 1L, -7L, 0x5EEDL, Long.MAX_VALUE}) {
            // Every third carriage is a non-room shell.
            List<Integer> s = stops(seed, i -> Math.floorMod(i, 3) != 2);
            for (int n = 1; n < s.size(); n++) {
                int gap = s.get(n) - s.get(n - 1);
                assertTrue(gap <= BrokerStopPlan.MAX_GAP, "seed " + seed + " gap " + gap + " at " + s.get(n));
            }
            assertEquals(2 * RANGE / BrokerStopPlan.SPACING, s.size(), 2.0);
        }
    }

    @Test
    @DisplayName("a rest stop on the first shell moves the broker to the next eligible shell")
    void restStopCollision() {
        long seed = 42L;
        int start = BrokerStopPlan.windowStart(seed, 5);
        IntPredicate restStopOnFirst = i -> i != start;
        assertFalse(BrokerStopPlan.isBrokerStop(seed, start, restStopOnFirst));
        assertTrue(BrokerStopPlan.isBrokerStop(seed, start + 1, restStopOnFirst));
        assertFalse(BrokerStopPlan.isBrokerStop(seed, start + 2, restStopOnFirst));
    }

    @Test
    @DisplayName("deterministic in (seed, carriage), and the jitter moves with the seed")
    void deterministic() {
        assertEquals(stops(9L, i -> true), stops(9L, i -> true));
        assertNotEquals(stops(9L, i -> true), stops(10L, i -> true));
    }
}

package games.brennan.dungeontrain.ship;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link TrainSubLevelDrain#pump}: ends when Sable has let go, never runs past the cap. */
final class TrainSubLevelDrainTest {

    private static final long CAP = 1_000_000_000L;

    @Test
    @DisplayName("ends a few ticks after the last removed sub-level is gone")
    void endsWhenDrained() {
        AtomicInteger ticks = new AtomicInteger();
        AtomicLong clock = new AtomicLong();
        // Sable drops the sub-levels on its 3rd tick.
        TrainSubLevelDrain.Pump pump = TrainSubLevelDrain.pump(
                () -> ticks.get() < 3, ticks::incrementAndGet, () -> clock.addAndGet(1_000), CAP);
        assertTrue(pump.drained());
        assertEquals(3 + TrainSubLevelDrain.SETTLE_TICKS - 1, pump.ticks());
    }

    @Test
    @DisplayName("nothing pending: only the settle ticks")
    void nothingPending() {
        AtomicLong clock = new AtomicLong();
        TrainSubLevelDrain.Pump pump = TrainSubLevelDrain.pump(
                () -> false, () -> {}, () -> clock.addAndGet(1_000), CAP);
        assertTrue(pump.drained());
        assertEquals(TrainSubLevelDrain.SETTLE_TICKS, pump.ticks());
    }

    @Test
    @DisplayName("a sub-level that reappears restarts the settle count")
    void settleRestarts() {
        AtomicInteger ticks = new AtomicInteger();
        AtomicLong clock = new AtomicLong();
        // Clear on ticks 1-2, pending again on tick 3, clear from tick 4.
        TrainSubLevelDrain.Pump pump = TrainSubLevelDrain.pump(
                () -> ticks.get() == 3, ticks::incrementAndGet, () -> clock.addAndGet(1_000), CAP);
        assertTrue(pump.drained());
        assertEquals(3 + TrainSubLevelDrain.SETTLE_TICKS, pump.ticks());
    }

    @Test
    @DisplayName("never drained: stops at the cap and says so")
    void stopsAtCap() {
        AtomicLong clock = new AtomicLong();
        AtomicInteger ticks = new AtomicInteger();
        // Each clock read advances 100 ms; the cap is 1 s.
        TrainSubLevelDrain.Pump pump = TrainSubLevelDrain.pump(
                () -> true, ticks::incrementAndGet, () -> clock.addAndGet(100_000_000L), CAP);
        assertFalse(pump.drained());
        assertTrue(pump.ticks() > 0 && pump.ticks() <= 10, "ticks=" + pump.ticks());
    }
}

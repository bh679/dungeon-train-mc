package games.brennan.dungeontrain.perks.effects.archivist.follow;

import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RelayRequestGateTest {

    private final AtomicLong now = new AtomicLong(1_000_000);
    private final RelayRequestGate gate = new RelayRequestGate(5_000, now::get);
    private final UUID a = UUID.randomUUID();
    private final UUID b = UUID.randomUUID();

    @Test
    void oneInFlightPerPlayer() {
        assertTrue(gate.tryStart(a));
        now.addAndGet(60_000);
        assertFalse(gate.tryStart(a), "still waiting on the first answer");
        assertTrue(gate.tryStart(b), "another player is not held up");
        gate.release(a);
        assertTrue(gate.tryStart(a));
    }

    @Test
    void spamWithinTheGapIsTurnedAway() {
        assertTrue(gate.tryStart(a));
        gate.release(a);
        for (int i = 0; i < 100; i++) {
            now.addAndGet(40);
            assertFalse(gate.tryStart(a));
        }
        now.addAndGet(1_000);
        assertTrue(gate.tryStart(a), "past the gap");
    }

    @Test
    void aTurnedAwayCallDoesNotRestartTheGap() {
        assertTrue(gate.tryStart(a));
        gate.release(a);
        now.addAndGet(4_000);
        assertFalse(gate.tryStart(a));
        now.addAndGet(1_000);
        assertTrue(gate.tryStart(a));
    }

    @Test
    void aClockThatWentBackDoesNotLockForever() {
        assertTrue(gate.tryStart(a));
        gate.release(a);
        now.addAndGet(-60_000);
        assertTrue(gate.tryStart(a));
    }

    @Test
    void forgetFreesTheSlot() {
        assertTrue(gate.tryStart(a));
        gate.forget(a);
        assertTrue(gate.tryStart(a));
    }
}

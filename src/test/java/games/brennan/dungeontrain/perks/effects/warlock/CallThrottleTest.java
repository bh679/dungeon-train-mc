package games.brennan.dungeontrain.perks.effects.warlock;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CallThrottleTest {

    private final CallThrottle t = new CallThrottle();
    private final UUID caller = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();
    private final UUID target = UUID.randomUUID();
    private final UUID target2 = UUID.randomUUID();

    @Test
    void firstCallGoesThrough() {
        assertEquals(0, t.waitTicks(caller, target, 100));
    }

    @Test
    void callerWaitsBetweenCallsEvenToAnotherPlayer() {
        t.sent(caller, target, 100);
        assertEquals(CallThrottle.CALLER_GAP_TICKS - 1, t.waitTicks(caller, target2, 101));
        assertEquals(0, t.waitTicks(caller, target2, 100 + CallThrottle.CALLER_GAP_TICKS));
    }

    @Test
    void targetIsNotFloodedByManyCallers() {
        t.sent(caller, target, 100);
        assertTrue(t.waitTicks(other, target, 150) > 0, "a second caller waits on the target");
        assertEquals(0, t.waitTicks(other, target2, 150), "but may call someone else");
        assertEquals(0, t.waitTicks(other, target, 100 + CallThrottle.TARGET_GAP_TICKS));
    }

    @Test
    void aTimeFromAnotherClockCountsAsRunOut() {
        t.sent(caller, target, 1_000_000);
        assertEquals(0, t.waitTicks(caller, target, 50), "a nap's new world starts its clock lower");
    }

    @Test
    void oldEntriesAreDropped() {
        for (int i = 0; i < 50; i++) t.sent(UUID.randomUUID(), UUID.randomUUID(), i * 1_000L);
        assertTrue(t.size() <= 2, "only the latest call is still within its gap");
    }

    @Test
    void forgetClearsBothSides() {
        t.sent(caller, target, 100);
        t.forget(caller);
        t.forget(target);
        assertEquals(0, t.waitTicks(caller, target, 101));
    }
}

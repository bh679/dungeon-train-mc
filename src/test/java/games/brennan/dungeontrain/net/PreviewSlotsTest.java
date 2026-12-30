package games.brennan.dungeontrain.net;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PreviewSlotsTest {

    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);

    private static PreviewSlots fullFor(UUID player) {
        PreviewSlots slots = new PreviewSlots();
        for (int i = 0; i < PreviewSlots.MAX_PER_PLAYER; i++) assertTrue(slots.tryTake(player));
        return slots;
    }

    @Test
    void onePlayerAtTheLimitDoesNotHoldUpAnother() {
        PreviewSlots slots = fullFor(A);
        assertFalse(slots.tryTake(A));
        assertTrue(slots.tryTake(B));
    }

    @Test
    void anAnswerFreesExactlyOneSlot() {
        PreviewSlots slots = fullFor(A);
        slots.release(A);
        assertTrue(slots.tryTake(A));
        assertFalse(slots.tryTake(A));
    }

    @Test
    void leavingFreesThemAllAndLateAnswersAddNone() {
        PreviewSlots slots = fullFor(A);
        slots.forget(A);
        slots.release(A);
        for (int i = 0; i < PreviewSlots.MAX_PER_PLAYER; i++) assertTrue(slots.tryTake(A));
        assertFalse(slots.tryTake(A));
    }
}

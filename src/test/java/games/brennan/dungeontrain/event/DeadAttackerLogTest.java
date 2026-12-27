package games.brennan.dungeontrain.event;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static games.brennan.dungeontrain.event.DeadAttackerLog.REPEAT_TICKS;
import static games.brennan.dungeontrain.event.DeadAttackerLog.due;
import static games.brennan.dungeontrain.event.DeadAttackerLog.isDeadAttacker;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure-logic coverage for {@link DeadAttackerLog}. */
final class DeadAttackerLogTest {

    @Test
    @DisplayName("only a dying or removed mob counts")
    void deadAttacker() {
        assertFalse(isDeadAttacker(false, false));
        assertTrue(isDeadAttacker(true, false));
        assertTrue(isDeadAttacker(false, true));
    }

    @Test
    @DisplayName("the same mob is logged once per repeat window; another mob at once")
    void cap() {
        assertFalse(due(7, 100 + REPEAT_TICKS - 1, 7, 100));
        assertTrue(due(7, 100 + REPEAT_TICKS, 7, 100));
        assertTrue(due(8, 101, 7, 100));
        assertTrue(due(7, 50, 7, 100));
    }
}

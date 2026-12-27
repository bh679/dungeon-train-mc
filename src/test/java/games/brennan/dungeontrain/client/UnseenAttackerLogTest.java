package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.client.UnseenAttackerLog.Reason;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static games.brennan.dungeontrain.client.UnseenAttackerLog.MAX_MELEE_DISTANCE_SQR;
import static games.brennan.dungeontrain.client.UnseenAttackerLog.REPEAT_TICKS;
import static games.brennan.dungeontrain.client.UnseenAttackerLog.due;
import static games.brennan.dungeontrain.client.UnseenAttackerLog.reason;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure-logic coverage for {@link UnseenAttackerLog}. */
final class UnseenAttackerLogTest {

    private static final double NEAR = 2.0 * 2.0;
    private static final double FAR = 20.0 * 20.0;

    @Test
    @DisplayName("a living, visible mob beside the player is not logged")
    void normalHitIsQuiet() {
        assertNull(reason(true, false, false, false, NEAR));
        assertNull(reason(true, false, false, false, MAX_MELEE_DISTANCE_SQR));
    }

    @Test
    @DisplayName("each way of being unseen has its own reason")
    void eachReason() {
        assertEquals(Reason.MISSING, reason(false, false, false, false, 0.0));
        assertEquals(Reason.PLOT, reason(true, true, false, false, FAR));
        assertEquals(Reason.DEAD, reason(true, false, true, false, NEAR));
        assertEquals(Reason.INVISIBLE, reason(true, false, false, true, NEAR));
        assertEquals(Reason.FAR, reason(true, false, false, false, FAR));
    }

    @Test
    @DisplayName("the most telling reason wins when several hold")
    void order() {
        assertEquals(Reason.MISSING, reason(false, true, true, true, FAR));
        assertEquals(Reason.PLOT, reason(true, true, true, true, FAR));
        assertEquals(Reason.DEAD, reason(true, false, true, true, FAR));
        assertEquals(Reason.INVISIBLE, reason(true, false, false, true, FAR));
    }

    @Test
    @DisplayName("one line per mob per repeat window, and a clock that went back logs again")
    void cap() {
        assertTrue(due(null, 5));
        assertFalse(due(100L, 100 + REPEAT_TICKS - 1));
        assertTrue(due(100L, 100 + REPEAT_TICKS));
        assertTrue(due(100L, 50));
    }
}

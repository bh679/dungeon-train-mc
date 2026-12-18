package games.brennan.dungeontrain.discord;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A join report waits for the client's content mode and goes out exactly once, whatever happens first. */
final class PendingWorldInfoTest {

    private static final UUID ID = new UUID(1, 2);
    private static final int WAIT = PendingWorldInfo.WAIT_TICKS;

    private final PendingWorldInfo pending = new PendingWorldInfo();

    @Test
    void knownModeReportsAtOnce() {
        assertTrue(pending.joined(ID, "Ash", true, 0));
        assertTrue(pending.expired(WAIT).isEmpty());
        assertNull(pending.left(ID));
    }

    @Test
    void waitsForTheMode() {
        assertFalse(pending.joined(ID, "Ash", false, 0));
        assertTrue(pending.expired(WAIT - 1).isEmpty());
        assertEquals("Ash", pending.modeArrived(ID, false), "a Kid's answer changes nothing but still releases it");
        assertNull(pending.modeArrived(ID, false));
        assertTrue(pending.expired(WAIT).isEmpty());
        assertNull(pending.left(ID));
    }

    @Test
    void neverToldReportsAfterTheWaitAndAgainIfItTurnsUpDifferent() {
        pending.joined(ID, "Ash", false, 100);
        assertEquals(Map.of(ID, "Ash"), pending.expired(100 + WAIT));
        assertTrue(pending.expired(101 + WAIT).isEmpty());
        assertEquals("Ash", pending.modeArrived(ID, true));
    }

    @Test
    void changingItMidWorldReportsAgain() {
        pending.joined(ID, "Ash", true, 0);
        assertNull(pending.modeArrived(ID, false), "another switch in the same packet is no news");
        assertEquals("Ash", pending.modeArrived(ID, true));
    }

    @Test
    void leavingSendsWhatWasWaiting() {
        pending.joined(ID, "Ash", false, 0);
        assertEquals("Ash", pending.left(ID));
        assertTrue(pending.expired(WAIT).isEmpty());
        assertNull(pending.modeArrived(ID, true), "gone players report nothing");
    }

    @Test
    void aModeBeforeTheJoinReportSaysNothingByItself() {
        assertNull(pending.modeArrived(ID, true));
    }
}

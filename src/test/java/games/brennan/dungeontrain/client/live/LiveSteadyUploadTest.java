package games.brennan.dungeontrain.client.live;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The constant bitrate is only for streams that go to Kick, and follows Kick during a stream without flapping. */
class LiveSteadyUploadTest {

    private static final long T0 = 1_000L;
    private static final long SETTLED = T0 + LiveSteadyUpload.SETTLE_MS;

    @Test
    void needsBothTheSwitchAndKick() {
        assertTrue(new LiveSteadyUpload(true, false).wanted());
        assertFalse(new LiveSteadyUpload(true, true).wanted(), "Kick does not get this stream");
        assertFalse(new LiveSteadyUpload(false, false).wanted(), "switched off");
    }

    @Test
    void kickGoingOffMidStreamTurnsItOffOnceSettled() {
        LiveSteadyUpload s = new LiveSteadyUpload(true, false);
        assertFalse(s.shouldSwitch(true, true, T0));
        assertFalse(s.shouldSwitch(true, true, SETTLED - 1));
        assertTrue(s.shouldSwitch(true, true, SETTLED));
        assertFalse(s.wanted());
        assertFalse(s.shouldSwitch(true, false, SETTLED + 1), "the new encoder already does it");
    }

    @Test
    void kickComingOnMidStreamTurnsItOnOnceSettled() {
        LiveSteadyUpload s = new LiveSteadyUpload(true, true);
        assertFalse(s.shouldSwitch(false, false, T0));
        assertTrue(s.shouldSwitch(false, false, SETTLED));
        assertTrue(s.wanted());
    }

    @Test
    void aShortBreakInKickChangesNothing() {
        LiveSteadyUpload s = new LiveSteadyUpload(true, false);
        assertFalse(s.shouldSwitch(true, true, T0));
        assertFalse(s.shouldSwitch(false, true, T0 + 30_000L));
        assertFalse(s.shouldSwitch(true, true, SETTLED), "the wait starts over");
    }

    @Test
    void switchedOffStaysOffWhateverKickDoes() {
        LiveSteadyUpload s = new LiveSteadyUpload(false, true);
        assertFalse(s.shouldSwitch(false, false, T0));
        assertFalse(s.shouldSwitch(false, false, SETTLED));
    }

    @Test
    void aRelayThatSaysNothingKeepsTheClaimsWord() {
        LiveSteadyUpload s = new LiveSteadyUpload(true, false);
        assertFalse(s.shouldSwitch(null, true, T0));
        assertFalse(s.shouldSwitch(null, true, SETTLED));
        assertTrue(s.wanted());
    }
}

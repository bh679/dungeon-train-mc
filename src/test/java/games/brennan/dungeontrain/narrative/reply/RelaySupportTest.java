package games.brennan.dungeontrain.narrative.reply;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RelaySupportTest {

    @Test
    void unknownUntilTheFirstAnswer() {
        RelaySupport s = new RelaySupport();
        assertFalse(s.uploadAllowed());
        assertFalse(s.fetchesEnabled());
        assertTrue(s.claimProbe(0), "the first probe goes at once");
        assertFalse(s.claimProbe(1));
    }

    @Test
    void oneOddAnswerDoesNotStopFetchesButDoesStopUploads() {
        RelaySupport s = new RelaySupport();
        s.good();
        s.bad();
        assertFalse(s.uploadAllowed(), "uploads stay strict");
        assertTrue(s.fetchesEnabled(), "fetches tolerate one");
        s.good();
        assertTrue(s.uploadAllowed());
    }

    @Test
    void severalInARowTurnFetchesOffAndItAsksAgainWithinAMinute() {
        RelaySupport s = new RelaySupport();
        s.good();
        for (int i = 0; i < RelaySupport.FAILURES_TO_DROP; i++) s.bad();
        assertFalse(s.fetchesEnabled());
        assertTrue(s.claimProbe(1000));
        assertFalse(s.claimProbe(1000 + RelaySupport.REPROBE_MS - 1));
        assertTrue(s.claimProbe(1000 + RelaySupport.REPROBE_MS));
    }

    @Test
    void aRelayThatNeverKnewRepliesIsAskedRarely() {
        RelaySupport s = new RelaySupport();
        assertTrue(s.claimProbe(0));
        s.bad();
        assertFalse(s.fetchesEnabled());
        assertFalse(s.claimProbe(RelaySupport.REPROBE_MS));
        assertTrue(s.claimProbe(RelaySupport.PROBE_NEVER_MS));
    }
}

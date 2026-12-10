package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.event.DifficultyChangePolicy.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A difficulty change never applies to the run in progress: who asks decides whether they are
 * prompted, the change waits for a dedicated server's restart, or it is refused.
 */
class DifficultyChangePolicyTest {

    @Test
    @DisplayName("The singleplayer host is prompted (next run or restart now)")
    void hostIsPrompted() {
        assertEquals(Outcome.PROMPT, DifficultyChangePolicy.decide(false, true, true));
    }

    @Test
    @DisplayName("A LAN guest is refused: only the host makes the next run")
    void lanGuestRefused() {
        assertEquals(Outcome.REFUSE, DifficultyChangePolicy.decide(false, true, false));
    }

    @Test
    @DisplayName("A command block or function on an integrated server is refused")
    void integratedNoPlayerRefused() {
        assertEquals(Outcome.REFUSE, DifficultyChangePolicy.decide(false, false, false));
    }

    @Test
    @DisplayName("An op on a dedicated server is prompted, and the answer queues for restart")
    void dedicatedPlayerPrompted() {
        assertEquals(Outcome.PROMPT, DifficultyChangePolicy.decide(true, true, false));
    }

    @Test
    @DisplayName("The dedicated console or a command block queues for the next restart")
    void dedicatedConsoleQueues() {
        assertEquals(Outcome.QUEUE_RESTART, DifficultyChangePolicy.decide(true, false, false));
    }

    @Test
    @DisplayName("Restart bank: carried gear on another profile is banked; same, blank or unisolated is not")
    void restartBank() {
        assertTrue(DifficultyRestartBankEvents.shouldBank(true, "normal", "hard"));
        assertFalse(DifficultyRestartBankEvents.shouldBank(true, "hard", "hard"));
        assertFalse(DifficultyRestartBankEvents.shouldBank(true, "", "hard"));
        assertFalse(DifficultyRestartBankEvents.shouldBank(true, null, "hard"));
        assertFalse(DifficultyRestartBankEvents.shouldBank(false, "normal", "hard"));
    }
}

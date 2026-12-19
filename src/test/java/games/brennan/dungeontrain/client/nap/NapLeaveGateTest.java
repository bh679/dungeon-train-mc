package games.brennan.dungeontrain.client.nap;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static games.brennan.dungeontrain.client.nap.NapLeaveGate.Step.CONFIRM;
import static games.brennan.dungeontrain.client.nap.NapLeaveGate.Step.LEAVE;
import static games.brennan.dungeontrain.client.nap.NapLeaveGate.Step.WAIT;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class NapLeaveGateTest {

    private static final long LIMIT = NapLeaveGate.MAIN_MENU_WAIT_MS;

    @Test
    @DisplayName("a backed up player leaves with no confirmation, however long it took")
    void backedUpLeaves() {
        assertEquals(LEAVE, NapLeaveGate.step(true, true, 0, LIMIT));
        assertEquals(LEAVE, NapLeaveGate.step(true, false, LIMIT + 1, LIMIT));
    }

    @Test
    @DisplayName("with no backup on its way, or one that failed, the player is asked at once")
    void noBackupConfirms() {
        assertEquals(CONFIRM, NapLeaveGate.step(false, false, 0, LIMIT));
    }

    @Test
    @DisplayName("a backup on its way is waited for, up to the limit")
    void waitsThenConfirms() {
        assertEquals(WAIT, NapLeaveGate.step(false, true, 0, LIMIT));
        assertEquals(WAIT, NapLeaveGate.step(false, true, LIMIT - 1, LIMIT));
        assertEquals(CONFIRM, NapLeaveGate.step(false, true, LIMIT, LIMIT));
    }

    @Test
    @DisplayName("Try Save gives a slow relay longer than Main Menu does")
    void trySaveWaitsLonger() {
        assertEquals(WAIT, NapLeaveGate.step(false, true, LIMIT, NapLeaveGate.TRY_SAVE_WAIT_MS));
        assertEquals(CONFIRM, NapLeaveGate.step(false, true, NapLeaveGate.TRY_SAVE_WAIT_MS, NapLeaveGate.TRY_SAVE_WAIT_MS));
    }
}

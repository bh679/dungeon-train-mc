package games.brennan.dungeontrain.client.nap;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static games.brennan.dungeontrain.client.nap.NapLeaveGate.Step.CONFIRM;
import static games.brennan.dungeontrain.client.nap.NapLeaveGate.Step.LEAVE;
import static games.brennan.dungeontrain.client.nap.NapLeaveGate.Step.WAIT;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class NapLeaveGateTest {

    @Test
    @DisplayName("a backed up player leaves with no confirmation, however long it took")
    void backedUpLeaves() {
        assertEquals(LEAVE, NapLeaveGate.step(true, true, 0));
        assertEquals(LEAVE, NapLeaveGate.step(true, true, NapLeaveGate.WAIT_MS + 1));
    }

    @Test
    @DisplayName("with no backup on its way the confirmation comes at once")
    void noBackupConfirms() {
        assertEquals(CONFIRM, NapLeaveGate.step(false, false, 0));
    }

    @Test
    @DisplayName("a backup on its way is waited for, up to the limit")
    void waitsThenConfirms() {
        assertEquals(WAIT, NapLeaveGate.step(false, true, 0));
        assertEquals(WAIT, NapLeaveGate.step(false, true, NapLeaveGate.WAIT_MS - 1));
        assertEquals(CONFIRM, NapLeaveGate.step(false, true, NapLeaveGate.WAIT_MS));
    }
}

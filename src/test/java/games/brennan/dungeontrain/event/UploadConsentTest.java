package games.brennan.dungeontrain.event;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UploadConsentTest {

    @Test
    void bothTheMachineAndThePlayerMustHaveSaidYes() {
        assertTrue(UploadConsent.allowed(true, true));
        assertFalse(UploadConsent.allowed(true, false), "a player who said no, on a server that said yes");
        assertFalse(UploadConsent.allowed(false, true), "a server or host that said no, whatever the player said");
        assertFalse(UploadConsent.allowed(false, false));
    }

    @Test
    void nobodyIsNeverAllowed() {
        assertFalse(UploadConsent.allowed(null));
        assertFalse(UploadConsent.machine(null));
    }
}

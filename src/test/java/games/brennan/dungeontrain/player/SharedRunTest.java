package games.brennan.dungeontrain.player;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The pure rules behind {@link SharedRun}: whose death ends a world, and which lives are shared. */
class SharedRunTest {

    @Test
    @DisplayName("a host alone on their own world ends it")
    void hostAloneEndsWorld() {
        assertTrue(SharedRun.endsWorld(true, true, false));
    }

    @Test
    @DisplayName("a host with a guest on does not end the world")
    void hostWithGuestKeepsWorld() {
        assertFalse(SharedRun.endsWorld(true, true, true));
    }

    @Test
    @DisplayName("a guest never ends the host's world, alone on it or not")
    void guestKeepsWorld() {
        assertFalse(SharedRun.endsWorld(true, false, false));
        assertFalse(SharedRun.endsWorld(true, false, true));
    }

    @Test
    @DisplayName("nobody ends a dedicated server's world")
    void dedicatedKeepsWorld() {
        assertFalse(SharedRun.endsWorld(false, false, false));
        assertFalse(SharedRun.endsWorld(false, true, false));
    }

    @Test
    @DisplayName("others are here with a second player, or with a guest still logging in")
    void othersHere() {
        assertFalse(SharedRun.othersHere(0, false));
        assertFalse(SharedRun.othersHere(1, false));
        assertTrue(SharedRun.othersHere(2, false));
        assertTrue(SharedRun.othersHere(1, true), "a guest mid-login is not in the player count yet");
    }

    @Test
    @DisplayName("a life is shared on a dedicated server, or while someone else is on the world")
    void sharedNow() {
        assertFalse(SharedRun.sharedNow(false, false));
        assertTrue(SharedRun.sharedNow(true, false));
        assertTrue(SharedRun.sharedNow(false, true));
    }
}

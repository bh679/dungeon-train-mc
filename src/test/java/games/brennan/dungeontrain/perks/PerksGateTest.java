package games.brennan.dungeontrain.perks;

import games.brennan.dungeonperks.perks.*;

import games.brennan.dungeontrain.trainperks.PerksLaunch;
import games.brennan.dungeontrain.trainperks.PendingPerksTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PerksGateTest {

    @AfterEach
    void reset() {
        PerksGate.clearClient();
        PendingPerksTest.take();
        PerksLaunch.setInRemoteWorld(false);
    }

    @Test
    @DisplayName("perks are launched: on with no relay answer, and no world is a perks test world by default")
    void onByDefault() {
        assertTrue(PerksLaunch.LAUNCHED, "perks launched on 2026-12-21: this build never waits for the relay");
        assertTrue(PerksGate.isOn());
        assertFalse(PerksGate.isTestWorld());
        assertTrue(PerksGate.isOnClient());
    }

    @Test
    @DisplayName("the client follows what the server says, and forgets it on leaving")
    void clientMirror() {
        PerksLaunch.setInRemoteWorld(true); // someone else's server: only its answer counts
        assertFalse(PerksGate.isOnClient());
        PerksGate.setClient(true);
        assertTrue(PerksGate.isOnClient());
        PerksGate.clearClient();
        assertFalse(PerksGate.isOnClient());
    }

    @Test
    @DisplayName("a pending perks test world is taken once")
    void pendingTakenOnce() {
        PendingPerksTest.set(true);
        assertTrue(PendingPerksTest.take());
        assertFalse(PendingPerksTest.take());
    }
}

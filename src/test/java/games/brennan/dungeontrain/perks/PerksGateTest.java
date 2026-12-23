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
    }

    @Test
    @DisplayName("perks are launched: on in every world, test world or not")
    void onEverywhere() {
        assertTrue(PerksLaunch.LAUNCHED, "perks launched with held.py launch perks");
        assertTrue(PerksGate.isOn());
        assertFalse(PerksGate.isTestWorld());
        assertTrue(PerksGate.isOnClient());
        assertFalse(PerksGate.isOn(null), "no player reads off");
    }

    @Test
    @DisplayName("the client stays on after leaving a world: the launch does not hang on the server's word")
    void clientMirror() {
        PerksGate.setClient(true);
        assertTrue(PerksGate.isOnClient());
        PerksGate.clearClient();
        assertTrue(PerksGate.isOnClient());
    }

    @Test
    @DisplayName("a pending perks test world is taken once")
    void pendingTakenOnce() {
        PendingPerksTest.set(true);
        assertTrue(PendingPerksTest.take());
        assertFalse(PendingPerksTest.take());
    }
}

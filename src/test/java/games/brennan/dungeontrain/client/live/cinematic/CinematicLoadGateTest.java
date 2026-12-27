package games.brennan.dungeontrain.client.live.cinematic;

import games.brennan.dungeontrain.config.LiveFeedClientConfig.CinematicShots;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CinematicLoadGateTest {

    @Test
    @DisplayName("Auto starts at 50 fps and 19 ticks a second, not below either")
    void autoStart() {
        assertTrue(CinematicLoadGate.canStart(CinematicShots.AUTO, 50, 19.0, true));
        assertFalse(CinematicLoadGate.canStart(CinematicShots.AUTO, 49, 20.0, true));
        assertFalse(CinematicLoadGate.canStart(CinematicShots.AUTO, 120, 18.9, true));
    }

    @Test
    @DisplayName("Auto cuts under 40 fps or under 18 ticks a second, and holds in between")
    void autoCut() {
        assertFalse(CinematicLoadGate.mustCut(CinematicShots.AUTO, 40, 18.0, true));
        assertTrue(CinematicLoadGate.mustCut(CinematicShots.AUTO, 39, 20.0, true));
        assertTrue(CinematicLoadGate.mustCut(CinematicShots.AUTO, 90, 17.9, true));
        // Between the two bars a running shot stays up but a new one would not start.
        assertFalse(CinematicLoadGate.canStart(CinematicShots.AUTO, 45, 20.0, true));
        assertFalse(CinematicLoadGate.mustCut(CinematicShots.AUTO, 45, 20.0, true));
    }

    @Test
    @DisplayName("High accepts a lower frame rate but the same tick speed")
    void highBars() {
        assertTrue(CinematicLoadGate.canStart(CinematicShots.HIGH, 35, 19.0, true));
        assertFalse(CinematicLoadGate.canStart(CinematicShots.HIGH, 34, 20.0, true));
        assertFalse(CinematicLoadGate.mustCut(CinematicShots.HIGH, 28, 18.0, true));
        assertTrue(CinematicLoadGate.mustCut(CinematicShots.HIGH, 27, 20.0, true));
        assertFalse(CinematicLoadGate.canStart(CinematicShots.HIGH, 200, 18.5, true));
        assertTrue(CinematicLoadGate.mustCut(CinematicShots.HIGH, 200, 17.0, true));
    }

    @Test
    @DisplayName("Unknown tick speed never blocks; an unmeasured frame rate does")
    void unknowns() {
        assertTrue(CinematicLoadGate.canStart(CinematicShots.AUTO, 60, -1, false));
        assertFalse(CinematicLoadGate.mustCut(CinematicShots.AUTO, 60, 0, false));
        assertFalse(CinematicLoadGate.canStart(CinematicShots.AUTO, 0, 20.0, true));
    }

    @Test
    @DisplayName("Off never starts and always cuts")
    void off() {
        assertFalse(CinematicLoadGate.canStart(CinematicShots.OFF, 300, 20.0, true));
        assertTrue(CinematicLoadGate.mustCut(CinematicShots.OFF, 300, 20.0, true));
    }
}

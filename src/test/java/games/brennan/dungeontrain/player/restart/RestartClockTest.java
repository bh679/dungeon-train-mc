package games.brennan.dungeontrain.player.restart;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RestartClockTest {

    private static final int WAIT = RestartClock.WAIT_TICKS;

    @Test
    @DisplayName("with the host away from the choice, guests may go back after two minutes, and not before")
    void hostAway() {
        RestartClock clock = RestartClock.start(100).tick(false, false, 200);
        assertFalse(clock.guestsMayGoBack(100 + WAIT - 1));
        assertTrue(clock.guestsMayGoBack(100 + WAIT));
        assertFalse(clock.goesBack(100 + WAIT));
    }

    @Test
    @DisplayName("the host gets the full two minutes from when they are back")
    void hostBack() {
        RestartClock clock = RestartClock.start(0).tick(true, false, 1000).tick(true, false, 1020);
        assertEquals(120, clock.secondsLeft(1000));
        assertFalse(clock.goesBack(WAIT + 999));
        assertTrue(clock.goesBack(WAIT + 1000));
        assertFalse(clock.guestsMayGoBack(WAIT + 1000));
    }

    @Test
    @DisplayName("waiting for answers does not use up the host's time")
    void asking() {
        RestartClock clock = RestartClock.start(0).tick(true, false, 0);
        for (int now = 20; now <= 3 * WAIT; now += 20) {
            clock = clock.tick(true, true, now);
            assertFalse(clock.goesBack(now));
        }
        assertEquals(120, clock.secondsLeft(3 * WAIT));
    }
}

package games.brennan.dungeontrain.client.live.cinematic;

import games.brennan.dungeontrain.client.live.cinematic.CinematicShotRules.Cut;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CinematicHeadroomTest {

    private static final CinematicHeadroom UNKNOWN = CinematicHeadroom.UNKNOWN;
    private static final CinematicHeadroom SMOOTH = new CinematicHeadroom(true, 0);

    @Test
    @DisplayName("Five seconds at 55 fps and 19 ticks a second or more earns the smooth mark")
    void earned() {
        assertEquals(SMOOTH, UNKNOWN.after(Cut.TIME, 100, 55, 19.0));
        assertEquals(SMOOTH, UNKNOWN.after(Cut.SCREEN, 300, 60, 20.0));
        // Tick speed never known: only the frame rate counts.
        assertEquals(SMOOTH, UNKNOWN.after(Cut.TIME, 100, 55, Double.MAX_VALUE));
    }

    @Test
    @DisplayName("A shot that dipped below either bar loses the mark")
    void lost() {
        assertEquals(UNKNOWN, SMOOTH.after(Cut.TIME, 100, 54, 20.0));
        assertEquals(UNKNOWN, SMOOTH.after(Cut.TIME, 100, 120, 18.9));
    }

    @Test
    @DisplayName("A shot under five seconds changes nothing")
    void tooShortToJudge() {
        assertEquals(SMOOTH, SMOOTH.after(Cut.COMBAT, 99, 30, 16.0));
        CinematicHeadroom slow = new CinematicHeadroom(false, 2);
        assertEquals(slow, slow.after(Cut.COMBAT, 99, 120, 20.0));
    }

    @Test
    @DisplayName("Cuts for load count up, however short the shot; a shot that ran resets them")
    void slowdowns() {
        CinematicHeadroom once = SMOOTH.after(Cut.LOAD, 10, 20, 20.0);
        assertEquals(new CinematicHeadroom(false, 1), once);
        assertEquals(new CinematicHeadroom(false, 2), once.after(Cut.LOAD, 500, 39, 20.0));
        assertEquals(UNKNOWN, once.after(Cut.TIME, 100, 45, 20.0));
    }
}

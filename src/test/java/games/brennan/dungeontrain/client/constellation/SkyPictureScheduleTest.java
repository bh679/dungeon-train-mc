package games.brennan.dungeontrain.client.constellation;

import static games.brennan.dungeontrain.client.constellation.SkyPictureSchedule.NEVER;
import static games.brennan.dungeontrain.client.constellation.SkyPictureSchedule.REDRAW_MS;
import static games.brennan.dungeontrain.client.constellation.SkyPictureSchedule.WANTED_GRACE_MS;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SkyPictureScheduleTest {

    private static final long T = 100_000L;

    // ---- keep: the picture is let go a second after nothing has asked for it ----

    @Test
    void neverAskedIsNotKept() {
        assertFalse(SkyPictureSchedule.keep(T, NEVER));
    }

    @Test
    void keptWhileAskedThisFrame() {
        assertTrue(SkyPictureSchedule.keep(T, T));
    }

    @Test
    void keptThroughTheGrace() {
        assertTrue(SkyPictureSchedule.keep(T + WANTED_GRACE_MS - 1, T));
        assertTrue(SkyPictureSchedule.keep(T + WANTED_GRACE_MS, T));
    }

    @Test
    void letGoAfterTheGrace() {
        assertFalse(SkyPictureSchedule.keep(T + WANTED_GRACE_MS + 1, T));
        assertFalse(SkyPictureSchedule.keep(T + 60_000, T));
    }

    // ---- redrawDue: early only when the crosshair's target changes ----

    @Test
    void firstPictureAlwaysDrawn() {
        assertTrue(SkyPictureSchedule.redrawDue(T, NEVER, false, "", null));
        assertTrue(SkyPictureSchedule.redrawDue(T, T, false, "", ""));
    }

    @Test
    void sameTargetWaitsForTheCadence() {
        assertFalse(SkyPictureSchedule.redrawDue(T + 1, T, true, "", ""));
        assertFalse(SkyPictureSchedule.redrawDue(T + REDRAW_MS - 1, T, true, "s:speed", "s:speed"));
        assertFalse(SkyPictureSchedule.redrawDue(T + 10, T, true, null, null));
    }

    @Test
    void cadenceRedrawsEvenWithNoChange() {
        assertTrue(SkyPictureSchedule.redrawDue(T + REDRAW_MS, T, true, "", ""));
        assertTrue(SkyPictureSchedule.redrawDue(T + REDRAW_MS, T, true, null, null));
    }

    @Test
    void starToStarRedrawsAtOnce() {
        assertTrue(SkyPictureSchedule.redrawDue(T + 1, T, true, "s:speed", "s:strength"));
    }

    @Test
    void starToEmptySkyRedrawsAtOnce() {
        assertTrue(SkyPictureSchedule.redrawDue(T + 1, T, true, "", "s:speed"));
        assertTrue(SkyPictureSchedule.redrawDue(T + 1, T, true, "s:speed", ""));
    }

    @Test
    void leavingOrEnteringTheDiscRedrawsAtOnce() {
        assertTrue(SkyPictureSchedule.redrawDue(T + 1, T, true, null, ""));
        assertTrue(SkyPictureSchedule.redrawDue(T + 1, T, true, "", null));
    }

    @Test
    void titleAndItsEyeAreDifferentTargets() {
        assertTrue(SkyPictureSchedule.redrawDue(T + 1, T, true, "t:miner:eye", "t:miner"));
        assertTrue(SkyPictureSchedule.redrawDue(T + 1, T, true, "s:root", "t:miner"));
    }
}

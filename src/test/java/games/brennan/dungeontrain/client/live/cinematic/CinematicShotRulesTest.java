package games.brennan.dungeontrain.client.live.cinematic;

import games.brennan.dungeontrain.client.live.cinematic.CinematicShotRules.Cut;
import games.brennan.dungeontrain.config.LiveFeedClientConfig.CinematicShots;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CinematicShotRulesTest {

    private static final CinematicHeadroom UNKNOWN = CinematicHeadroom.UNKNOWN;
    private static final CinematicHeadroom SMOOTH = new CinematicHeadroom(true, 0);

    @Test
    @DisplayName("Auto: 15 s shots 12 s apart in a new carriage, 25 s shots 8 s apart in a passed one")
    void autoTimings() {
        assertEquals(300, CinematicShotRules.shotTicks(CinematicShots.AUTO, false, UNKNOWN));
        assertEquals(240, CinematicShotRules.waitTicks(CinematicShots.AUTO, false, UNKNOWN, Cut.TIME));
        assertEquals(500, CinematicShotRules.shotTicks(CinematicShots.AUTO, true, UNKNOWN));
        assertEquals(160, CinematicShotRules.waitTicks(CinematicShots.AUTO, true, UNKNOWN, Cut.TIME));
    }

    @Test
    @DisplayName("High: 25 s shots 8 s apart in a new carriage, 40 s shots 5 s apart in a passed one")
    void highTimings() {
        assertEquals(500, CinematicShotRules.shotTicks(CinematicShots.HIGH, false, UNKNOWN));
        assertEquals(160, CinematicShotRules.waitTicks(CinematicShots.HIGH, false, UNKNOWN, Cut.TIME));
        assertEquals(800, CinematicShotRules.shotTicks(CinematicShots.HIGH, true, UNKNOWN));
        assertEquals(100, CinematicShotRules.waitTicks(CinematicShots.HIGH, true, UNKNOWN, Cut.TIME));
    }

    @Test
    @DisplayName("A passed carriage always gets longer shots, sooner, than a new one")
    void passedCarriagesGetMore() {
        for (CinematicShots mode : new CinematicShots[] {CinematicShots.AUTO, CinematicShots.HIGH}) {
            assertTrue(CinematicShotRules.shotTicks(mode, true, UNKNOWN) > CinematicShotRules.shotTicks(mode, false, UNKNOWN));
            assertTrue(CinematicShotRules.waitTicks(mode, true, UNKNOWN, Cut.TIME) < CinematicShotRules.waitTicks(mode, false, UNKNOWN, Cut.TIME));
        }
    }

    @Test
    @DisplayName("A smooth computer: longer shots, shorter gaps, in every mode and carriage")
    void smoothTimings() {
        assertSmooth(CinematicShots.AUTO, false, 25, 6);
        assertSmooth(CinematicShots.AUTO, true, 40, 4);
        assertSmooth(CinematicShots.HIGH, false, 40, 4);
        assertSmooth(CinematicShots.HIGH, true, 60, 3);
    }

    private static void assertSmooth(CinematicShots mode, boolean passed, int shot, int wait) {
        assertEquals(shot * 20, CinematicShotRules.shotTicks(mode, passed, SMOOTH));
        assertEquals(wait * 20, CinematicShotRules.waitTicks(mode, passed, SMOOTH, Cut.TIME));
    }

    @Test
    @DisplayName("Cuts for load in a row wait 20, 40, 80, then 120 s")
    void loadCutsWaitLonger() {
        int[] seconds = {20, 40, 80, 120, 120};
        for (int i = 0; i < seconds.length; i++) {
            CinematicHeadroom slow = new CinematicHeadroom(false, i + 1);
            assertEquals(seconds[i] * 20, CinematicShotRules.waitTicks(CinematicShots.AUTO, false, slow, Cut.LOAD));
            assertEquals(seconds[i] * 20, CinematicShotRules.waitTicks(CinematicShots.HIGH, true, slow, Cut.LOAD));
        }
        assertEquals(2400, CinematicShotRules.waitTicks(CinematicShots.AUTO, false,
            new CinematicHeadroom(false, 1000), Cut.LOAD));
    }

    @Test
    @DisplayName("After a fight the wait is the five quiet seconds and no more, in every mode and carriage")
    void combatCutWaitsFiveSeconds() {
        for (CinematicShots mode : new CinematicShots[] {CinematicShots.AUTO, CinematicShots.HIGH}) {
            assertEquals(100, CinematicShotRules.waitTicks(mode, true, UNKNOWN, Cut.COMBAT));
            assertEquals(100, CinematicShotRules.waitTicks(mode, false, UNKNOWN, Cut.COMBAT));
        }
    }

    @Test
    @DisplayName("A shot cut short by walking off, a menu or a blocked view is followed by another within 4 s")
    void shortWaitAfterMoving() {
        for (Cut cut : new Cut[] {Cut.LEFT_SPOT, Cut.SCREEN, Cut.VIEW_BLOCKED}) {
            for (CinematicShots mode : new CinematicShots[] {CinematicShots.AUTO, CinematicShots.HIGH}) {
                assertEquals(80, CinematicShotRules.waitTicks(mode, false, UNKNOWN, cut));
                assertEquals(80, CinematicShotRules.waitTicks(mode, true, UNKNOWN, cut));
            }
        }
    }

    @Test
    @DisplayName("An early shot waits 7 s; a no-show frees ordinary shots within 4 s and early ones after 15 s")
    void noShow() {
        assertEquals(140, CinematicShotRules.ARRIVE_WAIT);
        assertEquals(300, CinematicShotRules.NO_SHOW_PAUSE);
        assertEquals(80, CinematicShotRules.waitTicks(CinematicShots.AUTO, false, UNKNOWN, Cut.NO_SHOW));
        assertEquals(60, CinematicShotRules.waitTicks(CinematicShots.HIGH, true, SMOOTH, Cut.NO_SHOW));
    }

    @Test
    @DisplayName("Off never shows a shot")
    void offShowsNothing() {
        assertEquals(0, CinematicShotRules.shotTicks(CinematicShots.OFF, true, UNKNOWN));
        assertEquals(0, CinematicShotRules.shotTicks(CinematicShots.OFF, false, UNKNOWN));
    }
}

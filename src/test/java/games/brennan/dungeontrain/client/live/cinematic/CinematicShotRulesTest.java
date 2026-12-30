package games.brennan.dungeontrain.client.live.cinematic;

import games.brennan.dungeontrain.client.live.cinematic.CinematicShotRules.Cut;
import games.brennan.dungeontrain.config.LiveFeedClientConfig.CinematicShots;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CinematicShotRulesTest {

    @Test
    @DisplayName("Auto: 15 s shots 12 s apart in a new carriage, 25 s shots 8 s apart in a passed one")
    void autoTimings() {
        assertEquals(300, CinematicShotRules.shotTicks(CinematicShots.AUTO, false));
        assertEquals(240, CinematicShotRules.waitTicks(CinematicShots.AUTO, false, Cut.TIME));
        assertEquals(500, CinematicShotRules.shotTicks(CinematicShots.AUTO, true));
        assertEquals(160, CinematicShotRules.waitTicks(CinematicShots.AUTO, true, Cut.TIME));
    }

    @Test
    @DisplayName("High: 25 s shots 8 s apart in a new carriage, 40 s shots 5 s apart in a passed one")
    void highTimings() {
        assertEquals(500, CinematicShotRules.shotTicks(CinematicShots.HIGH, false));
        assertEquals(160, CinematicShotRules.waitTicks(CinematicShots.HIGH, false, Cut.TIME));
        assertEquals(800, CinematicShotRules.shotTicks(CinematicShots.HIGH, true));
        assertEquals(100, CinematicShotRules.waitTicks(CinematicShots.HIGH, true, Cut.TIME));
    }

    @Test
    @DisplayName("A passed carriage always gets longer shots, sooner, than a new one")
    void passedCarriagesGetMore() {
        for (CinematicShots mode : new CinematicShots[] {CinematicShots.AUTO, CinematicShots.HIGH}) {
            assertTrue(CinematicShotRules.shotTicks(mode, true) > CinematicShotRules.shotTicks(mode, false));
            assertTrue(CinematicShotRules.waitTicks(mode, true, Cut.TIME) < CinematicShotRules.waitTicks(mode, false, Cut.TIME));
        }
    }

    @Test
    @DisplayName("After a cut for load the computer gets a full minute, in every mode and carriage")
    void loadCutWaitsAMinute() {
        assertEquals(1200, CinematicShotRules.waitTicks(CinematicShots.AUTO, false, Cut.LOAD));
        assertEquals(1200, CinematicShotRules.waitTicks(CinematicShots.HIGH, true, Cut.LOAD));
    }

    @Test
    @DisplayName("After a fight the wait is the five quiet seconds and no more, in every mode and carriage")
    void combatCutWaitsFiveSeconds() {
        for (CinematicShots mode : new CinematicShots[] {CinematicShots.AUTO, CinematicShots.HIGH}) {
            assertEquals(100, CinematicShotRules.waitTicks(mode, true, Cut.COMBAT));
            assertEquals(100, CinematicShotRules.waitTicks(mode, false, Cut.COMBAT));
        }
    }

    @Test
    @DisplayName("A shot cut short by walking off, a menu or a blocked view is followed by another within 4 s")
    void shortWaitAfterMoving() {
        for (Cut cut : new Cut[] {Cut.LEFT_SPOT, Cut.SCREEN, Cut.VIEW_BLOCKED}) {
            for (CinematicShots mode : new CinematicShots[] {CinematicShots.AUTO, CinematicShots.HIGH}) {
                assertEquals(80, CinematicShotRules.waitTicks(mode, false, cut));
                assertEquals(80, CinematicShotRules.waitTicks(mode, true, cut));
            }
        }
    }

    @Test
    @DisplayName("Off never shows a shot")
    void offShowsNothing() {
        assertEquals(0, CinematicShotRules.shotTicks(CinematicShots.OFF, true));
        assertEquals(0, CinematicShotRules.shotTicks(CinematicShots.OFF, false));
    }
}

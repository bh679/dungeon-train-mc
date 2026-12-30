package games.brennan.dungeontrain.player.leave;

import games.brennan.dungeontrain.train.ContentsDespawnController;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BodyClockTest {

    private static final double AWAKE = ContentsDespawnController.DESPAWN_RADIUS_SQ;

    @Test
    void timePassesWithAPlayerBesideAnAwakeCarriage() {
        assertTrue(BodyClock.runs(true, false, 10 * 10, AWAKE));
    }

    @Test
    void timePassesRightUpToTheDistanceMobsStayAwakeAt() {
        assertTrue(BodyClock.runs(true, false, AWAKE, AWAKE));
    }

    @Test
    void aFriendStandingOffStopsTheClock() {
        // 60 blocks: past where the carriage keeps its mobs, well inside the old 128
        assertFalse(BodyClock.runs(true, false, 60 * 60, AWAKE));
    }

    @Test
    void storedMobsStopTheClockEvenWithAPlayerNear() {
        assertFalse(BodyClock.runs(true, true, 10 * 10, AWAKE));
    }

    @Test
    void anUnloadedCarriageStopsTheClock() {
        assertFalse(BodyClock.runs(false, false, 10 * 10, AWAKE));
    }

    @Test
    void anEmptyWorldStopsTheClock() {
        assertFalse(BodyClock.runs(true, false, Double.MAX_VALUE, AWAKE));
    }
}

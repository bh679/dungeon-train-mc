package games.brennan.dungeontrain.player.leave;

import games.brennan.dungeontrain.train.ContentsDespawnController;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BodyClockTest {

    private static final double AWAKE = ContentsDespawnController.DESPAWN_RADIUS_SQ;

    @Test
    void timePassesWithAPlayerBesideAnAwakeCarriage() {
        assertTrue(BodyClock.runs(true, false, 10 * 10, AWAKE, false));
    }

    @Test
    void timePassesRightUpToTheDistanceMobsStayAwakeAt() {
        assertTrue(BodyClock.runs(true, false, AWAKE, AWAKE, false));
    }

    @Test
    void aPlayerPastTheAwakeDistanceStopsTheClock() {
        assertFalse(BodyClock.runs(true, false, 60 * 60, AWAKE, false));
    }

    @Test
    void storedMobsStopTheClockEvenWithAPlayerNear() {
        assertFalse(BodyClock.runs(true, true, 10 * 10, AWAKE, false));
    }

    @Test
    void anUnloadedCarriageStopsTheClock() {
        assertFalse(BodyClock.runs(false, false, 10 * 10, AWAKE, false));
    }

    @Test
    void anEmptyWorldStopsTheClock() {
        assertFalse(BodyClock.runs(true, false, Double.MAX_VALUE, AWAKE, false));
    }

    @Test
    void aPartyOfDeadPlayersWatchingNeverWaitsOnAStoppedClock() {
        // Mobs stored, nobody in range, carriage gone: each alone stops the clock for a living party.
        assertTrue(BodyClock.runs(true, true, 10 * 10, AWAKE, true));
        assertTrue(BodyClock.runs(true, false, 60 * 60, AWAKE, true));
        assertTrue(BodyClock.runs(false, false, Double.MAX_VALUE, AWAKE, true));
    }

    @Test
    void theNearestPlayerIsWhoeverStandsClosestToTheCarriage() {
        List<Vec3> players = List.of(new Vec3(100, 64, 0), new Vec3(3, 64, 4), new Vec3(-50, 64, 0));
        assertEquals(25.0, BodyClock.nearestSq(players, 0, 64, 0), 1e-9);
        assertEquals(Double.MAX_VALUE, BodyClock.nearestSq(List.of(), 0, 64, 0));
    }

    @Test
    void aSpectatorHeldOnTheBodyLeashKeepsTheClockRunning() {
        // The clock counts whoever keeps the mobs awake, and a dead player watching a body is held
        // inside that distance (allowing for the body standing off the carriage's centre).
        double leash = games.brennan.dungeontrain.player.spectate.DeadSpectators.BODY_LEASH_BLOCKS;
        assertTrue(leash * leash < AWAKE);
        double atLeash = BodyClock.nearestSq(List.of(new Vec3(leash, 64, 0)), 0, 64, 0);
        assertTrue(BodyClock.runs(true, false, atLeash, AWAKE, false));
    }
}

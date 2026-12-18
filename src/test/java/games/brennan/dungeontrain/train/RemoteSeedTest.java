package games.brennan.dungeontrain.train;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RemoteSeedTest {

    private static final int GROUP = 3;
    private static final int LENGTH = 7;
    private static final int HALF_PAD = 3;
    private static final int SUB_STRIDE = GROUP * LENGTH + 2 * HALF_PAD;
    private static final double GAP = TrainCarriageAppender.TARGET_GAP_BLOCKS;

    @Test
    void seedAnchorStaysOnTheLattice() {
        // Oscar's train: anchors -2904, -2907, -2910 ...
        assertEquals(-2910, RemoteSeed.seedAnchor(-2910, -2904, GROUP));
        assertEquals(-2910, RemoteSeed.seedAnchor(-2909, -2904, GROUP));
        assertEquals(-2910, RemoteSeed.seedAnchor(-2908, -2904, GROUP));
        assertEquals(-3501, RemoteSeed.seedAnchor(-3500, -2904, GROUP));
        assertEquals(-2901, RemoteSeed.seedAnchor(-2900, -2904, GROUP));
        assertEquals(5, RemoteSeed.seedAnchor(6, -1, GROUP));
    }

    @Test
    void originMatchesTheEstimateTheCapWasJudgedWith() {
        int ref = -2910;
        double refMinX = -19158.0;
        for (double playerX : new double[] {-25079.0, -24000.5, -15000.0, 3000.25}) {
            int est = TrainCarriageAppender.estimatePIdx(ref, refMinX, playerX, GROUP, LENGTH, HALF_PAD, GAP);
            int anchor = RemoteSeed.seedAnchor(est, ref, GROUP);
            double origin = RemoteSeed.originX(refMinX, ref, anchor, GROUP, SUB_STRIDE, GAP);
            // The seeded group's own back pad reads back as its anchor's first carriage ...
            assertEquals(anchor, TrainCarriageAppender.estimatePIdx(ref, refMinX, origin + 0.01, GROUP, LENGTH, HALF_PAD, GAP));
            // ... and the player stands inside it.
            assertTrue(playerX >= origin - 1e-6 && playerX < origin + SUB_STRIDE + GAP, "player " + playerX + " outside seed " + origin);
        }
    }

    @Test
    void originIsWholeStridesFromTheReference() {
        assertEquals(100.0 - 2 * (SUB_STRIDE + GAP), RemoteSeed.originX(100.0, 0, -6, GROUP, SUB_STRIDE, GAP), 1e-9);
        assertEquals(100.0, RemoteSeed.originX(100.0, 0, 0, GROUP, SUB_STRIDE, GAP), 1e-9);
        assertThrows(IllegalArgumentException.class, () -> RemoteSeed.originX(0, 0, 1, GROUP, SUB_STRIDE, GAP));
    }

    @Test
    void waitsTheDelayInOneUnbrokenEpisode() {
        RemoteSeed.Sighting s = RemoteSeed.observe(null, 1000);
        for (long t = 1001; t < 1000 + RemoteSeed.SEED_DELAY_TICKS; t++) {
            s = RemoteSeed.observe(s, t);
            assertFalse(RemoteSeed.isDue(s, t));
        }
        s = RemoteSeed.observe(s, 1000 + RemoteSeed.SEED_DELAY_TICKS);
        assertTrue(RemoteSeed.isDue(s, 1000 + RemoteSeed.SEED_DELAY_TICKS));
    }

    @Test
    void leavingTheLineStartsTheWaitOver() {
        RemoteSeed.Sighting s = RemoteSeed.observe(null, 1000);
        s = RemoteSeed.observe(s, 1090);
        assertEquals(1090, s.firstTick(), "a 90-tick gap is a new episode");
        assertFalse(RemoteSeed.isDue(s, 1150));
        assertFalse(RemoteSeed.isDue(null, 5000));
    }

    @Test
    void cooldownBetweenRestarts() {
        assertTrue(RemoteSeed.cooldownElapsed(null, 10));
        assertFalse(RemoteSeed.cooldownElapsed(1000L, 1000 + RemoteSeed.SEED_COOLDOWN_TICKS - 1));
        assertTrue(RemoteSeed.cooldownElapsed(1000L, 1000 + RemoteSeed.SEED_COOLDOWN_TICKS));
        assertTrue(RemoteSeed.cooldownElapsed(1000L, 50), "a reset game clock does not lock it out");
    }

    @Test
    void forwardRunTopIsTheRegistryMaxForOneRun() {
        Set<Integer> run = Set.of(-9, -6, -3, 0, 3, 6);
        assertEquals(6, TrainCarriageAppender.forwardRunTop(run, -8, GROUP, 99));
        assertEquals(6, TrainCarriageAppender.forwardRunTop(run, 4, GROUP, 99));
        assertEquals(6, TrainCarriageAppender.forwardRunTop(run, 50, GROUP, 99), "ahead of the train: extend from its lead");
        assertEquals(6, TrainCarriageAppender.forwardRunTop(run, -40, GROUP, 99), "behind the train: its run");
    }

    @Test
    void forwardRunTopStopsAtTheGapAboveASeededRun() {
        // Old train at 0..6, a restart far behind at -600..-594.
        Set<Integer> two = Set.of(-600, -597, -594, 0, 3, 6);
        assertEquals(-594, TrainCarriageAppender.forwardRunTop(two, -598, GROUP, 99));
        assertEquals(-594, TrainCarriageAppender.forwardRunTop(two, -620, GROUP, 99));
        assertEquals(6, TrainCarriageAppender.forwardRunTop(two, 2, GROUP, 99));
        assertEquals(-594, TrainCarriageAppender.forwardRunTop(two, -300, GROUP, 99), "between runs: the one below");
    }

    @Test
    void forwardRunTopFallsBackForAnEmptyRegistry() {
        assertEquals(42, TrainCarriageAppender.forwardRunTop(Set.of(), 0, GROUP, 42));
        assertThrows(IllegalArgumentException.class, () -> TrainCarriageAppender.forwardRunTop(Set.of(0), 0, 0, 0));
    }
}

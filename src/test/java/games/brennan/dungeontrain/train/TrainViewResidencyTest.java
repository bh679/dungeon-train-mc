package games.brennan.dungeontrain.train;

import org.joml.primitives.AABBd;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrainViewResidencyTest {

    /** A 3-carriage group lying on the track, x 0..30, z 0..7. */
    private static final AABBd GROUP = new AABBd(0, 78, 0, 30, 86, 7);

    @Test
    void playerAboveOrInsideTheGroupIsInView() {
        assertTrue(TrainViewResidency.inView(GROUP, 15, 3, 32));
    }

    @Test
    void exactlyAtTheViewEdgeIsInView() {
        // 160 blocks beyond the back end of the group.
        assertTrue(TrainViewResidency.inView(GROUP, -160, 3, 160));
    }

    @Test
    void justBeyondTheViewEdgeIsNotInView() {
        assertFalse(TrainViewResidency.inView(GROUP, -160.5, 3, 160));
    }

    @Test
    void distanceIsMeasuredToTheNearestCorner() {
        // 120 back and 120 aside: ~170 blocks, inside 192, outside 160.
        assertTrue(TrainViewResidency.inView(GROUP, -120, 127, 192));
        assertFalse(TrainViewResidency.inView(GROUP, -120, 127, 160));
    }

    @Test
    void reachIsCappedAtSableTrackingRange() {
        // 32 chunks = 512 blocks, but Sable sends nothing past 320.
        assertEquals(320.0, TrainViewResidency.reachBlocks(32, 320.0));
        assertEquals(160.0, TrainViewResidency.reachBlocks(10, 320.0));
        assertEquals(512.0, TrainViewResidency.reachBlocks(32, 0.0));
    }

    @Test
    void heightIsIgnored() {
        // Gliding far above the train still sees it.
        assertEquals(0.0, TrainViewResidency.horizontalDistSq(GROUP, 10, 3));
    }

    @Test
    void viewChunksTakesTheSmallerOfClientAndServer() {
        assertEquals(12, TrainViewResidency.effectiveViewChunks(24, 12));
        assertEquals(8, TrainViewResidency.effectiveViewChunks(8, 12));
    }

    @Test
    void viewChunksFallsBackWhenNotReported() {
        assertEquals(12, TrainViewResidency.effectiveViewChunks(0, 12));
        assertEquals(16, TrainViewResidency.effectiveViewChunks(16, 0));
        assertEquals(TrainViewResidency.FALLBACK_VIEW_CHUNKS, TrainViewResidency.effectiveViewChunks(0, 0));
    }
}

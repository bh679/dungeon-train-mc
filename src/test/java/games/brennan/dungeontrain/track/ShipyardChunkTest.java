package games.brennan.dungeontrain.track;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link TrackGenerator#isShipyardChunk} is Sable's plot grid and nothing else: the world runs to the border. */
final class ShipyardChunkTest {

    private static final int GRID_MIN_BLOCK = 20_480_000;
    private static final int GRID_MAX_BLOCK = 20_742_143;

    private static boolean atBlock(int x, int z) {
        return TrackGenerator.isShipyardChunk(x >> 4, z >> 4);
    }

    @Test
    @DisplayName("the track line is world at every X out to the border")
    void trackLineIsWorld() {
        for (int x : new int[] {0, 9_999_999, 10_000_016, -10_000_016, 20_600_000, -20_600_000, 29_999_983, -29_999_984}) {
            assertFalse(atBlock(x, 0), "x=" + x);
            assertFalse(atBlock(x, 200), "x=" + x);
        }
    }

    @Test
    @DisplayName("the plot grid's corners are shipyard, one block outside them is not")
    void gridEdges() {
        assertTrue(atBlock(GRID_MIN_BLOCK, GRID_MIN_BLOCK));
        assertTrue(atBlock(GRID_MAX_BLOCK, GRID_MAX_BLOCK));
        assertTrue(atBlock(GRID_MIN_BLOCK, GRID_MAX_BLOCK));
        assertTrue(atBlock(20_500_000, 20_500_000));
        assertFalse(atBlock(GRID_MIN_BLOCK - 1, GRID_MIN_BLOCK));
        assertFalse(atBlock(GRID_MIN_BLOCK, GRID_MIN_BLOCK - 1));
        assertFalse(atBlock(GRID_MAX_BLOCK + 1, GRID_MAX_BLOCK));
        assertFalse(atBlock(GRID_MAX_BLOCK, GRID_MAX_BLOCK + 1));
    }

    @Test
    @DisplayName("the negative mirror of the grid is world")
    void negativeMirrorIsWorld() {
        assertFalse(atBlock(-20_500_000, -20_500_000));
        assertFalse(atBlock(20_500_000, -20_500_000));
        assertFalse(atBlock(-20_500_000, 20_500_000));
    }

    @Test
    @DisplayName("the copied grid constants still match Sable's")
    void constantsMatchSable() {
        assertEquals(SubLevelContainer.DEFAULT_LOG_PLOT_SIZE, TrackGenerator.SABLE_LOG_PLOT_SIZE);
        assertEquals(SubLevelContainer.DEFAULT_LOG_SIZE_LENGTH, TrackGenerator.SABLE_LOG_SIDE_LENGTH);
        assertEquals(SubLevelContainer.DEFAULT_ORIGIN, TrackGenerator.SABLE_ORIGIN);
    }
}

package games.brennan.dungeontrain.compat.vista;

import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.LongPredicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoadedRaySpanTest {

    private static final double RANGE = 64.0;
    private static final double EPS = 1.0e-9;
    private static final LongPredicate ALL = key -> true;

    private static LongPredicate only(long... keys) {
        Set<Long> set = new java.util.HashSet<>();
        for (long key : keys) {
            set.add(key);
        }
        return set::contains;
    }

    @Test
    void wholeRayLoadedKeepsItsRange() {
        assertEquals(RANGE, LoadedRaySpan.loadedLength(8, 8, 1, 0, RANGE, ALL), EPS);
        assertEquals(RANGE, LoadedRaySpan.loadedLength(8, 8, -0.6, 0.8, RANGE, ALL), EPS);
    }

    @Test
    void unloadedOriginChunkGivesNothing() {
        assertEquals(0.0, LoadedRaySpan.loadedLength(8, 8, 1, 0, RANGE, key -> false), EPS);
    }

    @Test
    void stopsJustShortOfTheFirstUnloadedChunk() {
        // Chunks x=0 and x=1 loaded; the ray leaves x=1 at block 32, 24 blocks from the origin.
        LongPredicate loaded = only(ChunkPos.asLong(0, 0), ChunkPos.asLong(1, 0));
        double length = LoadedRaySpan.loadedLength(8, 8, 1, 0, RANGE, loaded);
        assertEquals(24.0 - LoadedRaySpan.BORDER_MARGIN, length, EPS);
        assertTrue(8 + length < 32.0, "the shortened ray must end inside the loaded chunk");
    }

    @Test
    void rayShorterThanTheLoadedStretchIsUntouched() {
        LongPredicate loaded = only(ChunkPos.asLong(0, 0), ChunkPos.asLong(1, 0));
        assertEquals(20.0, LoadedRaySpan.loadedLength(8, 8, 1, 0, 20.0, loaded), EPS);
    }

    @Test
    void negativeDirectionAndCoordinates() {
        // From x=-8 (chunk -1) heading -X: chunk -2 is loaded, chunk -3 is not; border at x=-32.
        LongPredicate loaded = only(ChunkPos.asLong(-1, -1), ChunkPos.asLong(-2, -1));
        double length = LoadedRaySpan.loadedLength(-8, -8, -1, 0, RANGE, loaded);
        assertEquals(24.0 - LoadedRaySpan.BORDER_MARGIN, length, EPS);
    }

    @Test
    void diagonalRayMeasuresAlongTheRay() {
        // Direction (0.6, 0.8): reaches z=16 first, at t = 8 / 0.8 = 10.
        LongPredicate loaded = only(ChunkPos.asLong(0, 0));
        double length = LoadedRaySpan.loadedLength(8, 8, 0.6, 0.8, RANGE, loaded);
        assertEquals(10.0 - LoadedRaySpan.BORDER_MARGIN, length, EPS);
    }

    @Test
    void steepRayUsesItsHorizontalPartOnly() {
        // Looking mostly down: horizontal part 0.1 per block, so the x=16 border is 80 blocks away.
        LongPredicate loaded = only(ChunkPos.asLong(0, 0));
        assertEquals(RANGE, LoadedRaySpan.loadedLength(8, 8, 0.1, 0, RANGE, loaded), EPS);
    }

    @Test
    void straightUpOrDownNeverLeavesItsChunk() {
        LongPredicate loaded = only(ChunkPos.asLong(0, 0));
        assertEquals(RANGE, LoadedRaySpan.loadedLength(8, 8, 0, 0, RANGE, loaded), EPS);
    }

    @Test
    void cornerCrossingChecksTheChunkBesideTheCorner() {
        // Exact diagonal through the corner (16, 16): the side chunk (1, 0) is asked for.
        List<Long> asked = new ArrayList<>();
        LongPredicate recording = key -> {
            asked.add(key);
            return true;
        };
        double d = Math.sqrt(0.5);
        LoadedRaySpan.loadedLength(8, 8, d, d, 20.0, recording);
        assertEquals(List.of(ChunkPos.asLong(0, 0), ChunkPos.asLong(1, 0), ChunkPos.asLong(1, 1)), asked);
    }

    @Test
    void visitsEachChunkInOrderAlongALongRay() {
        List<Long> asked = new ArrayList<>();
        LongPredicate recording = key -> {
            asked.add(key);
            return true;
        };
        LoadedRaySpan.loadedLength(8, 8, 1, 0, RANGE, recording);
        // 8 → 72: chunks 0, 1, 2, 3, 4.
        assertEquals(5, asked.size());
        assertEquals(ChunkPos.asLong(4, 0), asked.get(4));
    }

    @Test
    void zeroRangeOnALoadedChunkIsZero() {
        assertEquals(0.0, LoadedRaySpan.loadedLength(8, 8, 1, 0, 0.0, ALL), EPS);
    }
}

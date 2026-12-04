package games.brennan.dungeontrain.track;

import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A deferred platform part waits for its chunk AND that chunk's eight neighbours, so the live stamp's
 * edge reads never make the server thread generate a chunk.
 */
final class StairsPlatformPendingTest {

    private static Set<Long> keysAround(int cx, int cz) {
        Set<Long> out = new HashSet<>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) out.add(ChunkPos.asLong(cx + dx, cz + dz));
        }
        return out;
    }

    @Test
    @DisplayName("neighbourhood is the 3x3 around the chunk, centre first")
    void neighbourhood() {
        long key = ChunkPos.asLong(5, 2);
        long[] n = StairsPlatformPending.neighbourhood(key);
        assertEquals(9, n.length);
        assertEquals(key, n[0]);
        assertEquals(keysAround(5, 2), new HashSet<>(Arrays.stream(n).boxed().toList()));
    }

    @Test
    @DisplayName("neighbourhood across the negative axes")
    void neighbourhoodNegative() {
        long[] n = StairsPlatformPending.neighbourhood(ChunkPos.asLong(-1, 0));
        assertEquals(keysAround(-1, 0), new HashSet<>(Arrays.stream(n).boxed().toList()));
        assertTrue(new HashSet<>(Arrays.stream(n).boxed().toList()).contains(ChunkPos.asLong(-2, -1)));
    }

    @Test
    @DisplayName("ready only when the chunk and all eight neighbours are loaded")
    void ready() {
        long key = ChunkPos.asLong(10, -3);
        Set<Long> loaded = keysAround(10, -3);
        assertTrue(StairsPlatformPending.ready(key, loaded::contains));

        for (long missing : keysAround(10, -3)) {
            Set<Long> partial = new HashSet<>(loaded);
            partial.remove(missing);
            assertFalse(StairsPlatformPending.ready(key, partial::contains),
                "should wait while chunk " + ChunkPos.getX(missing) + "," + ChunkPos.getZ(missing) + " is unloaded");
        }
    }

    @Test
    @DisplayName("stamp when ready; wait while its chunk is loaded or for the grace after a load; else drop")
    void step() {
        long grace = StairsPlatformPending.UNLOADED_GRACE_TICKS;
        assertEquals(StairsPlatformPending.Step.STAMP, StairsPlatformPending.step(true, true, 0));
        assertEquals(StairsPlatformPending.Step.WAIT, StairsPlatformPending.step(false, true, 100_000));
        // ChunkEvent.Load fires before getChunkNow can see the chunk: a fresh key must not be lost.
        assertEquals(StairsPlatformPending.Step.WAIT, StairsPlatformPending.step(false, false, 0));
        assertEquals(StairsPlatformPending.Step.WAIT, StairsPlatformPending.step(false, false, grace - 1));
        assertEquals(StairsPlatformPending.Step.DROP, StairsPlatformPending.step(false, false, grace));
    }
}

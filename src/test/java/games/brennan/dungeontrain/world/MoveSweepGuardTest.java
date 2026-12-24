package games.brennan.dungeontrain.world;

import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongPredicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MoveSweepGuardTest {

    /** A player's box with its feet at the given spot. */
    private static AABB playerAt(double x, double y, double z) {
        return new AABB(x - 0.3, y, z - 0.3, x + 0.3, y + 1.8, z + 0.3);
    }

    private static final LongPredicate ALL_LOADED = key -> true;

    @Test
    void anOrdinaryStepInLoadedChunksIsAllowed() {
        assertEquals(MoveSweepGuard.Verdict.ALLOW,
            MoveSweepGuard.check(playerAt(8, 80, 8), new Vec3(0.2, 0, 0.1), ALL_LOADED));
    }

    @Test
    void aHundredKilometreMoveIsRefusedWithoutLookingAtChunks() {
        AtomicInteger lookups = new AtomicInteger();
        MoveSweepGuard.Verdict verdict = MoveSweepGuard.check(playerAt(18.5, -59, -99998.5),
            new Vec3(2866.7, 138.5, 100002.0), key -> {
                lookups.incrementAndGet();
                return true;
            });
        assertEquals(MoveSweepGuard.Verdict.TOO_FAR, verdict);
        assertEquals(0, lookups.get());
    }

    @Test
    void aLongFallIsRefusedOnlyPastTheSpanLimit() {
        assertEquals(MoveSweepGuard.Verdict.ALLOW,
            MoveSweepGuard.check(playerAt(8, 300, 8), new Vec3(0, -300, 0), ALL_LOADED));
        assertEquals(MoveSweepGuard.Verdict.TOO_FAR,
            MoveSweepGuard.check(playerAt(8, 300, 8), new Vec3(0, -600, 0), ALL_LOADED));
    }

    @Test
    void aMoveIntoAChunkThatIsNotLoadedIsRefused() {
        long missing = ChunkPos.asLong(2, 0);
        LongPredicate loaded = key -> key != missing;
        assertEquals(MoveSweepGuard.Verdict.UNLOADED,
            MoveSweepGuard.check(playerAt(20, 80, 8), new Vec3(14, 0, 0), loaded));
        assertEquals(MoveSweepGuard.Verdict.ALLOW,
            MoveSweepGuard.check(playerAt(20, 80, 8), new Vec3(5, 0, 0), loaded));
    }

    @Test
    void standingBesideAnUnloadedChunkCountsAsTouchingIt() {
        // Collision reads one block past the box, so the neighbour is read from here.
        long missing = ChunkPos.asLong(1, 0);
        LongPredicate loaded = key -> key != missing;
        assertEquals(MoveSweepGuard.Verdict.UNLOADED,
            MoveSweepGuard.check(playerAt(15.0, 80, 8), Vec3.ZERO, loaded));
        assertEquals(MoveSweepGuard.Verdict.ALLOW,
            MoveSweepGuard.check(playerAt(12.0, 80, 8), Vec3.ZERO, loaded));
    }

    @Test
    void negativeCoordinatesLandInTheRightChunk() {
        long missing = ChunkPos.asLong(-1, -6251);
        LongPredicate loaded = key -> key != missing;
        assertEquals(MoveSweepGuard.Verdict.UNLOADED,
            MoveSweepGuard.check(playerAt(-8, -59, -100008), Vec3.ZERO, loaded));
        assertEquals(MoveSweepGuard.Verdict.ALLOW,
            MoveSweepGuard.check(playerAt(8, -59, -99990), Vec3.ZERO, loaded));
    }

    @Test
    void theEchoAfterATeleportIsStill() {
        assertTrue(MoveSweepGuard.isStill(Vec3.ZERO));
        assertTrue(MoveSweepGuard.isStill(new Vec3(1.0e-6, 0, 0)));
        assertFalse(MoveSweepGuard.isStill(new Vec3(0.01, 0, 0)));
    }
}

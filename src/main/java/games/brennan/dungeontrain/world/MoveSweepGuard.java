package games.brennan.dungeontrain.world;

import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.function.LongPredicate;

/**
 * Decides whether the server may run collision for a player's move packet without loading or
 * generating a chunk for it.
 *
 * <p><b>Why:</b> {@code handleMovePlayer} moves the player by the gap between the packet and the
 * server's own position, and collision reads every chunk the swept box touches. A chunk that is
 * queued but not built makes the server thread wait for it to generate (17 s in one player's stall
 * dumps). Singleplayer skips the "moved too quickly" check, so when client and server disagreed by
 * 100 km (a respawn the client had not caught up with) the server tested every block on the way:
 * 58 s. In normal play the box only touches loaded chunks: a client only has chunks whose
 * neighbours the server has already loaded.</p>
 */
public final class MoveSweepGuard {

    /** A sweep longer than this on one axis is refused without counting chunks. */
    public static final double MAX_SPAN_BLOCKS = 512.0;
    /** Collision looks one block past the box (fences, walls); stay a little clear of that. */
    private static final double MARGIN_BLOCKS = 1.5;
    /** Below this the packet is the echo of a teleport, not a move. */
    private static final double STILL_SQR = 1.0e-8;

    /**
     * A/B seam and support switch: {@code -Ddungeontrain.moveGuard=false} lets every move through
     * as vanilla does.
     */
    public static final boolean ENABLED = !"false".equalsIgnoreCase(System.getProperty("dungeontrain.moveGuard"));

    public enum Verdict { ALLOW, TOO_FAR, UNLOADED }

    private MoveSweepGuard() {}

    /**
     * @param box         the player's bounding box where the server has them
     * @param delta       the move the packet asks for
     * @param chunkLoaded {@code ChunkPos.asLong} to whether that chunk is loaded now
     */
    public static Verdict check(AABB box, Vec3 delta, LongPredicate chunkLoaded) {
        if (Math.abs(delta.x) > MAX_SPAN_BLOCKS || Math.abs(delta.y) > MAX_SPAN_BLOCKS
                || Math.abs(delta.z) > MAX_SPAN_BLOCKS) {
            return Verdict.TOO_FAR;
        }
        AABB swept = box.expandTowards(delta).inflate(MARGIN_BLOCKS, 0.0, MARGIN_BLOCKS);
        int minX = Mth.floor(swept.minX) >> 4;
        int maxX = Mth.floor(swept.maxX) >> 4;
        int minZ = Mth.floor(swept.minZ) >> 4;
        int maxZ = Mth.floor(swept.maxZ) >> 4;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (!chunkLoaded.test(ChunkPos.asLong(x, z))) return Verdict.UNLOADED;
            }
        }
        return Verdict.ALLOW;
    }

    /** Whether the packet asks for no move at all (the position echo that follows a teleport). */
    public static boolean isStill(Vec3 delta) {
        return delta.lengthSqr() < STILL_SQR;
    }
}

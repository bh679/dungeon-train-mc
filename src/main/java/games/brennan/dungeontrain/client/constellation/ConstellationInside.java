package games.brennan.dungeontrain.client.constellation;

import dev.ryanhcode.sable.api.sublevel.ClientSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import games.brennan.dungeontrain.perks.block.ConstellationBlocks;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.function.Predicate;

/**
 * Is the player standing in a constellation block, in the world or on a carriage?
 *
 * <p>"In" means any part of the player's box overlaps one, so a single block at foot level counts; for
 * the cosmic carpet, the box widened by {@link ConstellationBlocks#CARPET_REACH} on X and Z (a 2x2
 * square centred on the carpet).
 * The box is sampled at its four bottom/middle/top corners and its centre line rather than walked
 * block by block: the box is 0.6 wide, so those points touch every block it can overlap.</p>
 *
 * <p><b>Carriages:</b> a carriage's blocks live in its Sable plot, far away and only reachable through
 * the plot's own chunks (not {@code ClientLevel#getBlockState}). For each carriage whose box is near
 * the player, the sample points are carried into its plot with the inverse of its render pose and read
 * from its chunks, the same way {@code SkyboxBlockIndex} reads carriage skybox blocks.</p>
 */
final class ConstellationInside {

    private static final double INSET = 0.02;

    private ConstellationInside() {}

    /** Sample points reused every frame (render thread only): {@link #POINTS} x, y, z triples. */
    private static final int POINTS = 27;
    private static final double[] SCRATCH = new double[POINTS * 3];
    private static final BlockPos.MutableBlockPos CURSOR = new BlockPos.MutableBlockPos();
    private static final Vector3d LOCAL = new Vector3d();

    static boolean test(ClientLevel level, Player player, float partialTick) {
        if (!ConstellationBlocks.active()) return false;
        Vec3 feet = player.getPosition(partialTick);
        double h = player.getBbHeight();
        // Either constellation block, under the body itself.
        fill(feet, player.getBbWidth() / 2.0 - INSET, h, SCRATCH);
        if (any(level, SCRATCH, partialTick, ConstellationBlocks::isLive)) return true;
        // The cosmic carpet reaches further: a 2x2 square centred on it (the body widened on X and Z).
        fill(feet, player.getBbWidth() / 2.0 + ConstellationBlocks.CARPET_REACH - INSET, h, SCRATCH);
        return any(level, SCRATCH, partialTick, ConstellationBlocks::isLiveCarpet);
    }

    private static boolean any(ClientLevel level, double[] points, float partialTick, Predicate<BlockState> counts) {
        for (int i = 0; i < points.length; i += 3) {
            CURSOR.set(points[i], points[i + 1], points[i + 2]);
            if (counts.test(level.getBlockState(CURSOR))) return true;
        }
        return onCarriage(level, points, partialTick, counts);
    }

    /** {@link #samplePoints(Vec3, double, double)} into {@code out} as x, y, z triples, in the same order. */
    static void fill(Vec3 feet, double half, double h, double[] out) {
        int i = 0;
        for (int yi = 0; yi < 3; yi++) {
            double y = yi == 0 ? INSET : yi == 1 ? h / 2.0 : h - INSET;
            for (int xi = -1; xi <= 1; xi++) {
                double dx = xi < 0 ? -half : xi == 0 ? 0 : half;
                for (int zi = -1; zi <= 1; zi++) {
                    double dz = zi < 0 ? -half : zi == 0 ? 0 : half;
                    out[i++] = feet.x + dx;
                    out[i++] = feet.y + y;
                    out[i++] = feet.z + dz;
                }
            }
        }
    }

    /**
     * Points through a box {@code 2 * half} wide and {@code h} tall standing at {@code feet}: a 3x3 grid
     * (corners, edge middles, centre) at the bottom, middle and top. Neighbouring points are under a block
     * apart for any box up to 2 wide, so they touch every block it overlaps. The readable form of what
     * {@link #fill} writes each frame; the tests hold the two to the same numbers.
     */
    static Vec3[] samplePoints(Vec3 feet, double half, double h) {
        double[] ys = {INSET, h / 2.0, h - INSET};
        double[] across = {-half, 0, half};
        Vec3[] out = new Vec3[ys.length * across.length * across.length];
        int i = 0;
        for (double y : ys) {
            for (double dx : across) {
                for (double dz : across) out[i++] = feet.add(dx, y, dz);
            }
        }
        return out;
    }

    private static boolean onCarriage(ClientLevel level, double[] points, float partialTick,
                                      Predicate<BlockState> counts) {
        ClientSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return false;
        int last = points.length - 3;
        AABB near = new AABB(points[0], points[1], points[2], points[last], points[last + 1], points[last + 2])
            .inflate(3.0);
        for (ClientSubLevel sub : container.getAllSubLevels()) {
            BoundingBox3dc box = sub.boundingBox();
            if (box == null || !box.intersects(near)) continue;
            Pose3dc pose = sub.renderPose(partialTick);
            LevelPlot plot = sub.getPlot();
            if (pose == null || plot == null) continue;
            long lastKey = Long.MIN_VALUE;
            LevelChunk chunk = null;
            for (int i = 0; i < points.length; i += 3) {
                LOCAL.set(points[i], points[i + 1], points[i + 2]);
                pose.transformPositionInverse(LOCAL); // single-arg form: maps in place
                CURSOR.set(LOCAL.x, LOCAL.y, LOCAL.z);
                long key = ChunkPos.asLong(CURSOR.getX() >> 4, CURSOR.getZ() >> 4);
                if (key != lastKey) {
                    chunk = chunkOf(plot, key);
                    lastKey = key;
                }
                if (chunk != null && counts.test(chunk.getBlockState(CURSOR))) return true;
            }
        }
        return false;
    }

    /** The plot's loaded chunk at {@code key}, or null: a carriage holds few, so a scan beats building a map. */
    private static LevelChunk chunkOf(LevelPlot plot, long key) {
        for (PlotChunkHolder holder : plot.getLoadedChunks()) {
            LevelChunk chunk = holder.getChunk();
            if (chunk != null && chunk.getPos().toLong() == key) return chunk;
        }
        return null;
    }
}

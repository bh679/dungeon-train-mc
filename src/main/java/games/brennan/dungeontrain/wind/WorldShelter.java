package games.brennan.dungeontrain.wind;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Is a point inside something built or dug out of the <b>world's</b> own blocks? The frostbite's shelter off the
 * train ({@link EndFrostbite}): an End city, a village house, a player's hut, a cave or a lidded hole all count.
 *
 * <p>Read from the blocks, not from structure records, because most End bands are copied out of the real End as
 * plain blocks and carry no record of their buildings.</p>
 * <ol>
 *   <li><b>A roof</b>: something solid within {@link #ROOF_SCAN} blocks overhead. Tested first, so open ground
 *       costs one short column.</li>
 *   <li><b>Walls</b>: of eight directions, at least {@link #WALLS_NEEDED} are blocked within {@link #WALL_REACH}
 *       blocks at both foot and head height. That leaves room for a doorway or for the two open ends of a straight
 *       tunnel, but not for the open side of an overhang.</li>
 * </ol>
 *
 * <p>Runs against a {@link GroundExposure.Solidity} probe so it can be tested without a level.</p>
 */
final class WorldShelter {

    /** Tall enough for the open shaft of an End city's wide tower, seen from its bottom floor. */
    static final int ROOF_SCAN = 32;
    static final double WALL_REACH = 12.0;
    static final int WALLS_NEEDED = 6;
    /** Heights above the feet a wall must be at (the two blocks a standing player fills). */
    private static final double[] WALL_ROWS = {0.3, 1.3};
    /** Short enough that a diagonal ray can't step over a block. */
    private static final double RAY_STEP = 0.5;
    private static final int DIRECTIONS = 8;

    private WorldShelter() {}

    static boolean enclosed(Entity e) {
        Level level = e.level();
        // One position for the whole scan: it can read several hundred blocks.
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        GroundExposure.Solidity probe = (x, y, z) -> solid(level, pos.set(x, y, z));
        return enclosed(probe, e.getX(), e.getY() + 0.05, e.getZ(), Math.max(0.2, e.getEyeHeight()));
    }

    /** True when {@code probe} has a roof over and walls around feet {@code (x, y, z)} with eyes {@code eye} above. */
    static boolean enclosed(GroundExposure.Solidity probe, double x, double y, double z, double eye) {
        return roofed(probe, x, y + eye, z) && walls(probe, x, y, z) >= WALLS_NEEDED;
    }

    private static boolean roofed(GroundExposure.Solidity probe, double x, double eyeY, double z) {
        for (int dy = 1; dy <= ROOF_SCAN; dy++) {
            if (probe.solid(x, eyeY + dy, z)) return true;
        }
        return false;
    }

    /** How many of the eight directions are blocked at every one of {@link #WALL_ROWS}. */
    private static int walls(GroundExposure.Solidity probe, double x, double y, double z) {
        int walls = 0;
        for (int i = 0; i < DIRECTIONS; i++) {
            double angle = i * 2.0 * Math.PI / DIRECTIONS;
            if (wallToward(probe, x, y, z, Math.cos(angle), Math.sin(angle))) walls++;
        }
        return walls;
    }

    private static boolean wallToward(GroundExposure.Solidity probe, double x, double y, double z, double dx, double dz) {
        for (double rise : WALL_ROWS) {
            if (!blocked(probe, x, y + rise, z, dx, dz)) return false;
        }
        return true;
    }

    private static boolean blocked(GroundExposure.Solidity probe, double x, double y, double z, double dx, double dz) {
        for (double d = RAY_STEP; d <= WALL_REACH; d += RAY_STEP) {
            if (probe.solid(x + dx * d, y, z + dz * d)) return true;
        }
        return false;
    }

    /** Never loads a chunk: one that isn't there reads as open. */
    private static boolean solid(Level level, BlockPos pos) {
        if (!level.isLoaded(pos)) return false;
        BlockState s = level.getBlockState(pos);
        return !s.isAir() && s.blocksMotion();
    }
}

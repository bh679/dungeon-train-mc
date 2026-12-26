package games.brennan.dungeontrain.ship.sable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.List;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;

/**
 * Where a walking mob should head when its target stands over a carriage's edge.
 *
 * <p>Carriage groups are 0.4 blocks apart. A player standing on that join is held up by the edge of a
 * deck, but the block cell at their feet belongs to neither: its column in the carriage's plot is
 * empty all the way down. Vanilla {@code GroundPathNavigation.createPath} answers an empty column by
 * scanning up instead, so the mob aims at the top of the world and climbs or wanders off.</p>
 *
 * <p>A player is 0.6 wide, so whatever holds them up is in a cell next to theirs. That is the cell
 * picked here.</p>
 */
public final class NearestDeckCell {

    /** How far under the target to look for the deck: a jumping player's feet are up to two cells above it. */
    static final int MAX_DROP = 3;

    /** The tallest block top a mob can stand on inside its own feet cell (a slab, a carpet). */
    static final double STEP_HEIGHT = 0.6;

    /** Collision top reported for a cell whose chunk is not loaded: neither floor nor room to stand. */
    static final double UNKNOWN = Double.NaN;

    /** Sides first, corners after: a side is always the nearer of the two. */
    private static final List<BlockPos> NEIGHBOURS = List.of(
            new BlockPos(-1, 0, 0), new BlockPos(1, 0, 0), new BlockPos(0, 0, -1), new BlockPos(0, 0, 1),
            new BlockPos(-1, 0, -1), new BlockPos(-1, 0, 1), new BlockPos(1, 0, -1), new BlockPos(1, 0, 1));

    private NearestDeckCell() {}

    /**
     * {@code target}, or the deck cell beside it when {@code target} is a carriage plot cell with
     * nothing under it. World targets and targets above any block come back unchanged.
     */
    public static BlockPos forTarget(ServerLevel level, BlockPos target) {
        LevelChunk chunk = loadedChunk(level, target);
        if (chunk == null || !emptyToBottom(target, level.getMinBuildHeight(), pos -> chunk.getBlockState(pos).isAir())) {
            return target;
        }
        if (CarriagePlotResolver.subLevelAt(level, chunk.getPos()) == null) return target;
        return beside(target, pos -> collisionTop(level, pos));
    }

    /** Whether {@code target} and every cell under it are air. Stops at the first block, normally the one below. */
    static boolean emptyToBottom(BlockPos target, int minY, Predicate<BlockPos> isAir) {
        BlockPos.MutableBlockPos pos = target.mutable();
        while (pos.getY() >= minY) {
            if (!isAir.test(pos)) return false;
            pos.move(Direction.DOWN);
        }
        return true;
    }

    /** The nearest cell around {@code target} a mob can stand in, highest first; {@code target} if there is none. */
    static BlockPos beside(BlockPos target, ToDoubleFunction<BlockPos> collisionTop) {
        for (int drop = 0; drop <= MAX_DROP; drop++) {
            for (BlockPos offset : NEIGHBOURS) {
                BlockPos cell = target.offset(offset).below(drop);
                if (standable(cell, collisionTop)) return cell;
            }
        }
        return target;
    }

    private static boolean standable(BlockPos cell, ToDoubleFunction<BlockPos> collisionTop) {
        double feet = collisionTop.applyAsDouble(cell);
        boolean held = feet > 0.0 ? feet <= STEP_HEIGHT
                : feet == 0.0 && collisionTop.applyAsDouble(cell.below()) > 0.0;
        return held && collisionTop.applyAsDouble(cell.above()) == 0.0;
    }

    /** Height of the block's collision inside its cell: 0 for none, {@link #UNKNOWN} if not loaded. */
    private static double collisionTop(ServerLevel level, BlockPos pos) {
        LevelChunk chunk = loadedChunk(level, pos);
        if (chunk == null) return UNKNOWN;
        BlockState state = chunk.getBlockState(pos);
        if (state.isAir()) return 0.0;
        VoxelShape shape = state.getCollisionShape(level, pos);
        return shape.isEmpty() ? 0.0 : shape.max(Direction.Axis.Y);
    }

    /** {@code getChunkNow}, so a path search can never load a chunk on the server thread. */
    private static LevelChunk loadedChunk(ServerLevel level, BlockPos pos) {
        return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
    }
}

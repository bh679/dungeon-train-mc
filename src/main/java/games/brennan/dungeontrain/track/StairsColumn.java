package games.brennan.dungeontrain.track;

import games.brennan.dungeontrain.worldgen.feature.StrippableFoliage;
import it.unimi.dsi.fastutil.shorts.ShortList;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * Keeps a stamped staircase climbable from the ground to the deck. A stairs template only writes the
 * cells it fills, and vanilla re-checks every cell once it is down, so two things can cost a player
 * the climb: a tree growing through the open cells, and a ladder rung with nothing behind it.
 */
final class StairsColumn {

    /** Open rows kept over the top step — a player standing on it is under two blocks tall. */
    static final int HEADROOM = 2;

    private StairsColumn() {}

    /**
     * Clear leaves, logs and vines out of the 3×3 column from {@code floorY} to {@link #HEADROOM} rows
     * over {@code topY}. Run before the platform and the stairs are stamped, so wooden stairs keep
     * their own logs.
     */
    static void clearFoliage(WorldGenLevel level, int originX, int originZ, int floorY, int topY,
                             int sizeX, int sizeZ) {
        clearFoliage(level, new BoundingBox(originX, floorY, originZ,
            originX + sizeX - 1, topY + HEADROOM, originZ + sizeZ - 1));
    }

    /** {@link #clearFoliage(WorldGenLevel, int, int, int, int, int, int)} over exactly {@code box}. */
    static void clearFoliage(WorldGenLevel level, BoundingBox box) {
        BlockState air = Blocks.AIR.defaultBlockState();
        for (BlockPos pos : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(),
                box.maxX(), box.maxY(), box.maxZ())) {
            if (StrippableFoliage.isStrippable(level.getBlockState(pos))) {
                level.setBlock(pos, air, Block.UPDATE_CLIENTS);
            }
        }
    }

    /**
     * Dig solid ground out of the 3×3 column, from the row over {@code floorY} to {@link #HEADROOM} rows
     * over {@code topY}. The stairs start on the lowest ground they find, so a ledge or a cave roof over
     * that spot would fill the space between their steps: a template's open cells are not stamped. The
     * bottom row is the ground the stairs stand on and stays, as do water, lava and plants. Run before
     * the platform and the stairs are stamped.
     */
    static void clearGround(WorldGenLevel level, int originX, int originZ, int floorY, int topY,
                            int sizeX, int sizeZ) {
        BlockState air = Blocks.AIR.defaultBlockState();
        for (BlockPos pos : BlockPos.betweenClosed(originX, floorY + 1, originZ,
                originX + sizeX - 1, topY + HEADROOM, originZ + sizeZ - 1)) {
            if (level.getBlockState(pos).blocksMotion()) level.setBlock(pos, air, Block.UPDATE_CLIENTS);
        }
    }

    /**
     * Put back the ladder rungs {@code placeInWorld} just dropped. Its last pass removes any rung with
     * no wall behind it, and the bed is not laid yet when a pillar's stairs go down. Written without a
     * neighbour check, so they stay until a block right behind one changes.
     *
     * <p>Every rung is also taken off its chunk's post-processing list ({@link #unmark}), standing or not.</p>
     *
     * @param topRung  highest row to put a rung back in. A pillar's is the bed's own row: over it is
     *                 the train's path, where nothing can stand behind a rung
     * @param origin   the origin the template was placed at
     * @param settings the settings it was placed with — mirror and clip box included
     */
    static void restoreRungs(WorldGenLevel level, StructureTemplate template, BlockPos origin,
                             StructurePlaceSettings settings, int topRung) {
        BoundingBox clip = settings.getBoundingBox();
        for (StructureTemplate.StructureBlockInfo rung : template.filterBlocks(origin, settings, Blocks.LADDER)) {
            if (rung.pos().getY() > topRung) continue;
            if (clip != null && !clip.isInside(rung.pos())) continue;
            unmark(level.getChunk(rung.pos()), rung.pos());
            if (level.getBlockState(rung.pos()).is(Blocks.LADDER)) continue;
            // filterBlocks turns the state with the template but does not mirror it.
            level.setBlock(rung.pos(), rung.state().mirror(settings.getMirror()),
                Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
    }

    /**
     * Put a wall behind every rung in {@code shaft} that hangs over a cave: the open cells right behind
     * the ladder are filled with the rock nearest to them in the same column, so the patch looks like the
     * wall around it. Cells holding any solid block are left alone.
     *
     * @param shaft  the rows and columns to look for rungs in
     * @param region the only cells to write, or {@code null} for no limit
     */
    static void backRungs(WorldGenLevel level, BoundingBox shaft, @Nullable BoundingBox region) {
        for (BlockPos rung : BlockPos.betweenClosed(shaft.minX(), shaft.minY(), shaft.minZ(),
                shaft.maxX(), shaft.maxY(), shaft.maxZ())) {
            if (region != null && !region.isInside(rung)) continue;
            BlockState state = level.getBlockState(rung);
            if (!state.is(Blocks.LADDER)) continue;
            BlockPos behind = rung.relative(state.getValue(LadderBlock.FACING).getOpposite());
            if (region != null && !region.isInside(behind)) continue;
            if (level.getBlockState(behind).blocksMotion()) continue;
            level.setBlock(behind, nearestRock(level, behind, shaft.minY(), shaft.maxY()), Block.UPDATE_CLIENTS);
        }
    }

    /** The closest whole block over or under {@code pos}, from {@code minY} to {@code maxY}; stone if none. */
    private static BlockState nearestRock(WorldGenLevel level, BlockPos pos, int minY, int maxY) {
        for (int d = 1; d <= maxY - minY; d++) {
            for (int y : new int[] {pos.getY() - d, pos.getY() + d}) {
                if (y < minY || y > maxY) continue;
                BlockPos at = pos.atY(y);
                BlockState state = level.getBlockState(at);
                if (state.isCollisionShapeFullBlock(level, at) && !state.hasBlockEntity()
                    && !(state.getBlock() instanceof FallingBlock)) return state;
            }
        }
        return Blocks.STONE.defaultBlockState();
    }

    /**
     * Forget that {@code pos} was to be checked against its neighbours when the chunk first goes live.
     * Worldgen files a cell there for a mushroom, a magma block or cave water, and the filing outlasts
     * the block: a rung since put in that cell would be checked instead, and drop if it hangs over a cave.
     */
    static void unmark(ChunkAccess chunk, BlockPos pos) {
        ShortList marks = chunk.getPostProcessing()[chunk.getSectionIndex(pos.getY())];
        if (marks == null) return;
        short cell = ProtoChunk.packOffsetCoordinates(pos);
        marks.removeIf((short mark) -> mark == cell);
    }
}

package games.brennan.dungeontrain.track;

import games.brennan.dungeontrain.worldgen.feature.StrippableFoliage;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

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
     * Put back the ladder rungs {@code placeInWorld} just dropped. Its last pass removes any rung with
     * no wall behind it, and the bed is not laid yet when a pillar's stairs go down. Written without a
     * neighbour check, so they stay until a block right behind one changes.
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
            if (level.getBlockState(rung.pos()).is(Blocks.LADDER)) continue;
            // filterBlocks turns the state with the template but does not mirror it.
            level.setBlock(rung.pos(), rung.state().mirror(settings.getMirror()),
                Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
    }
}

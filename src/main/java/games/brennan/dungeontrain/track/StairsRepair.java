package games.brennan.dungeontrain.track;

import games.brennan.dungeontrain.editor.PillarTemplateStore;
import games.brennan.dungeontrain.template.GateContext;
import games.brennan.dungeontrain.track.variant.TrackKind;
import games.brennan.dungeontrain.track.variant.TrackVariantRegistry;
import games.brennan.dungeontrain.world.StairsLocationData;
import games.brennan.dungeontrain.worldgen.GenDeterminismLog;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.List;

/**
 * Puts back what a chunk's own generation did to the stairs beside the track.
 *
 * <p>A staircase is stamped by one chunk, but every chunk around it may still write over it: a tunnel
 * lays its floor and walls through the top, a tree grows into the steps, a cave opens behind a ladder
 * and the rungs drop. The track feature is the last thing a chunk decorates with, so each chunk ends
 * by stamping again whatever part of a nearby staircase it can write. Whichever chunk comes last, the
 * staircase is whole.</p>
 */
public final class StairsRepair {

    /** How far the outermost stairs column stands from the corridor's edge (a tunnel shaft's). */
    private static final int OUTERMOST = TrackGenerator.STAIRS_Z + 1;

    private StairsRepair() {}

    /** The blocks a chunk may write while it decorates: its own columns and one chunk either side. */
    static BoundingBox window(int chunkX, int chunkZ, int minY, int maxY) {
        return new BoundingBox((chunkX << 4) - 16, minY, (chunkZ << 4) - 16,
            (chunkX << 4) + 31, maxY, (chunkZ << 4) + 31);
    }

    /** Whether a chunk in this row can write to any staircase, on either side of the line. */
    public static boolean rowReaches(int chunkZ, TrackGeometry g) {
        return (chunkZ << 4) - 16 <= g.trackZMax() + OUTERMOST && (chunkZ << 4) + 31 >= g.trackZMin() - OUTERMOST;
    }

    /**
     * Run last in a chunk's track pass.
     *
     * @param tunneled whether this chunk's own pass just laid tunnel, which may have gone over a
     *                 pillar's stairs — its own included
     */
    public static void afterChunk(WorldGenLevel level, ServerLevel serverLevel, int chunkX, int chunkZ,
                                  TrackGeometry g, boolean tunneled) {
        if (TrackGenerator.isShipyardChunk(chunkX, chunkZ)) return;
        TrackGenerator.repairDownStairsAcrossChunks(level, serverLevel, chunkX, chunkZ, g);
        repairPillarStairs(level, serverLevel, chunkX, chunkZ, g, tunneled);
    }

    private static void repairPillarStairs(WorldGenLevel level, ServerLevel serverLevel, int chunkX, int chunkZ,
                                           TrackGeometry g, boolean tunneled) {
        BoundingBox window = window(chunkX, chunkZ, level.getMinBuildHeight(), level.getMaxBuildHeight() - 1);
        List<StairsLocationData.Box> near = StairsLocationData.get(serverLevel).near((chunkX << 4) + 7, 16 + 16);
        for (StairsLocationData.Box box : near) {
            if (!isPillarColumn(box, g)) continue;
            BoundingBox region = TrackGenerator.intersect(columnOf(box), window);
            if (region == null) continue;
            int centerX = box.minX() + 1;
            // Its own chunk stamped it a moment ago: only a tunnel can have come between.
            boolean own = centerX >> 4 == chunkX && g.trackCenterZ() >> 4 == chunkZ;
            if (own && !tunneled) continue;
            if (tunneled) openColumn(level, region, g.bedY());
            restamp(level, serverLevel, box, centerX, g, region);
            GenDeterminismLog.log("stairs", "repair worldX=%d fromChunk=%d,%d", centerX, chunkX, chunkZ);
        }
    }

    /** Whether {@code box} is a pillar's 3×3 stair column, not its platform or a tunnel's shaft. */
    static boolean isPillarColumn(StairsLocationData.Box box, TrackGeometry g) {
        return box.kind() == StairsLocationData.Kind.PILLAR_STAIRS
            && box.maxY() == TrackGenerator.upStairsTopInclusive(g)
            && box.maxX() - box.minX() == TrackGenerator.STAIRS_X - 1
            && box.maxZ() - box.minZ() == TrackGenerator.STAIRS_Z - 1
            && box.minZ() == TrackGenerator.upStairsOriginZ(isFlipped(box, g), g);
    }

    /** {@code true} for stairs on the -Z side of the line. */
    private static boolean isFlipped(StairsLocationData.Box box, TrackGeometry g) {
        return box.minZ() < g.trackZMin();
    }

    /** The stair column with the open rows over its top step. */
    static BoundingBox columnOf(StairsLocationData.Box box) {
        return new BoundingBox(box.minX(), box.minY(), box.minZ(),
            box.maxX(), box.maxY() + StairsColumn.HEADROOM, box.maxZ());
    }

    /** Clear {@code column} from the bed's row up — the rows a tunnel fills. Below them is not its work. */
    static void openColumn(WorldGenLevel level, BoundingBox column, int bedY) {
        BlockState air = Blocks.AIR.defaultBlockState();
        for (BlockPos pos : BlockPos.betweenClosed(column.minX(), Math.max(column.minY(), bedY), column.minZ(),
                column.maxX(), column.maxY(), column.maxZ())) {
            if (!level.getBlockState(pos).isAir()) level.setBlock(pos, air, Block.UPDATE_CLIENTS);
        }
    }

    private static void restamp(WorldGenLevel level, ServerLevel serverLevel, StairsLocationData.Box box,
                                int centerX, TrackGeometry g, BoundingBox region) {
        long worldSeed = level.getSeed();
        String name = TrackVariantRegistry.pickName(TrackKind.ADJUNCT_STAIRS, worldSeed, centerX,
            GateContext.atWorldX(serverLevel, centerX));
        PillarTemplateStore.getAdjunctFor(serverLevel, PillarAdjunct.STAIRS, name).ifPresent(template -> {
            StairsColumn.clearFoliage(level, region);
            TrackGenerator.stampStairsDescendingWorldgen(level, template, TrackGenerator.stairsSidecar(name), name,
                box.minX(), box.minZ(), box.maxY(), box.minY(), /*topRung*/ g.bedY(), isFlipped(box, g),
                worldSeed, centerX, region);
        });
    }
}

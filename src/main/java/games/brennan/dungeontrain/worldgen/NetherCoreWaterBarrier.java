package games.brennan.dungeontrain.worldgen;

import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import games.brennan.dungeontrain.worldgen.feature.OverworldDecorationGuard;
import net.minecraft.server.level.ServerLevel;

/**
 * Keeps overworld water from flowing into the real-Nether core.
 *
 * <p>The mountains around a Nether band are real overworld terrain, and their lush caves keep their lakes and
 * pools. Where the core's caverns cut into one of those caves, the water would pour down the netherrack wall
 * into the Nether. So a water spread whose source column is outside the core and whose destination column is
 * inside it is refused ({@code FlowingFluidNetherCoreMixin}); the water stays where it is, on its own side of
 * the wall. Water already in a core column (none is placed there, but a bucket or a copied Otherside cell)
 * flows as vanilla, and lava is never touched.</p>
 *
 * <p>A core column is the stamp's own test ({@link OverworldDecorationGuard#isCoreColumn}): core at the
 * edge-waved X, not owned by the End band. Each side is judged with its own chunk's cycle, so a mix-zone
 * seam is handled.</p>
 */
public final class NetherCoreWaterBarrier {

    private NetherCoreWaterBarrier() {}

    /** Whether water at {@code (fromX, fromZ)} may not spread to {@code (toX, toZ)} in the overworld. */
    public static boolean blocksSpread(ServerLevel overworld, int fromX, int fromZ, int toX, int toZ) {
        if (fromX == toX && fromZ == toZ) return false;             // straight down: same column
        if (NetherBand.startX(overworld) == NetherBand.OFF) return false;
        WorldGenCycle toCycle = MixBand.cycleAtColumn(overworld, toX, toZ);
        if (!mayBeCore(toCycle, toX)) return false;                 // cheap: no core within the edge wave
        long seed = DungeonTrainWorldData.get(overworld).getGenerationSeed();
        boolean endBandActive = DisintegrationBand.startX(overworld) != DisintegrationBand.OFF;
        WorldGenCycle fromCycle = MixBand.cycleAtColumn(overworld, fromX, fromZ);
        return crossesIntoCore(fromCycle, toCycle, seed, endBandActive, fromX, fromZ, toX, toZ);
    }

    /** True when the spread leaves a non-core column for a core column. Pure. */
    static boolean crossesIntoCore(WorldGenCycle fromCycle, WorldGenCycle toCycle, long seed, boolean endBandActive,
                                   int fromX, int fromZ, int toX, int toZ) {
        if (!OverworldDecorationGuard.isCoreColumn(toCycle, seed, endBandActive, toX, toZ)) return false;
        return !OverworldDecorationGuard.isCoreColumn(fromCycle, seed, endBandActive, fromX, fromZ);
    }

    /**
     * False when no core lies within the edge wave of {@code x}, so the column can't be core whatever its Z.
     * The core is one span far wider than the wave, so its two ends and the middle are enough.
     */
    static boolean mayBeCore(WorldGenCycle cycle, int x) {
        int shift = NetherMountainTerrain.maxEdgeShift();
        return cycle.isNetherCore(x) || cycle.isNetherCore(x - shift) || cycle.isNetherCore(x + shift);
    }
}

package games.brennan.dungeontrain.worldgen;

import games.brennan.dungeontrain.building.BuildingCategorySettings;
import games.brennan.dungeontrain.worldgen.legacy.LegacyBandKind;
import games.brennan.dungeontrain.worldgen.legacy.LegacyBands;

/**
 * Which building band a chunk is in: one of {@link BuildingCategorySettings#HOSTABLE}, or null where no
 * building may stand. Pure — seed, cycle and chunk only — so worldgen workers, the start veto's memo and
 * unit tests all read the same answer.
 *
 * <p>The order keeps what generated before categories existed: the WWOO stretch first (reported as
 * {@link TrainPhase#OVERWORLD}), then the Lost City era by its per-chunk roll, crossfades included — the
 * Lost City's own fade-in and exit margin stay in {@link LostCityStructures#density}. The other bands keep
 * {@link LostCityStructures#EXIT_MARGIN_BLOCKS} clear of both their edges, where the next band's generator
 * may drop a building's pieces.</p>
 */
public final class BuildingBand {

    private BuildingBand() {}

    /** The building band of chunk {@code (chunkX, chunkZ)}, or null. */
    public static TrainPhase of(long seed, WorldGenCycle cycle, int chunkX, int chunkZ) {
        if (cycle == null) return null;
        int x = chunkX << 4;
        if (cycle.overworldStyleAt(x) == CycleLayout.Style.WWOO) return TrainPhase.OVERWORLD;
        LegacyBandKind kind = LegacyBands.kindOfChunk(seed, cycle, chunkX, chunkZ);
        if (kind == LegacyBandKind.LOST_CITY) return TrainPhase.LOST_CITY;
        WorldGenCycle chunkCycle = MixBand.cycleFor(cycle, seed, chunkX, chunkZ);
        if (kind == LegacyBandKind.LARGE_BIOMES && clearInLegacy(chunkCycle, kind, x)) return TrainPhase.LARGE_BIOMES;
        if (kind == LegacyBandKind.AMPLIFIED && clearInLegacy(chunkCycle, kind, x)) return TrainPhase.AMPLIFIED;
        if (clearInUpsideDown(chunkCycle, x)) return TrainPhase.UPSIDE_DOWN;
        return null;
    }

    /** The chunk at {@code x} and a building's reach either side lie in legacy band {@code kind}'s core. */
    static boolean clearInLegacy(WorldGenCycle cycle, LegacyBandKind kind, int x) {
        int m = LostCityStructures.EXIT_MARGIN_BLOCKS;
        return cycle.isInLegacyBand(kind, x - m) && cycle.isInLegacyBand(kind, x + 15 + m);
    }

    /** The chunk at {@code x} and a building's reach either side lie in the upside-down band. */
    static boolean clearInUpsideDown(WorldGenCycle cycle, int x) {
        int m = LostCityStructures.EXIT_MARGIN_BLOCKS;
        return cycle.isInUpsideDownBand(x - m) && cycle.isInUpsideDownBand(x + 15 + m);
    }
}

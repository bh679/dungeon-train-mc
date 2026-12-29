package games.brennan.dungeontrain.worldgen.feature;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.track.StairsRepair;
import games.brennan.dungeontrain.track.TrackGenerator;
import games.brennan.dungeontrain.track.TrackGeometry;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.tunnel.TunnelGenerator;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import games.brennan.dungeontrain.worldgen.GenProfiler;
import games.brennan.dungeontrain.worldgen.UpsideDownBand;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import org.slf4j.Logger;

/**
 * Worldgen feature that paints the train's bed + rails AND the pillars
 * supporting them into a chunk during generation. Newly generated chunks
 * thus have the full corridor (track, clearance, pillars) as part of the
 * chunk save itself, with zero ongoing tick cost.
 *
 * <p>Pillars are placed first (before bed/rails) so the ground probe sees
 * raw terrain instead of the bed/rail rows. Each chunk plants the pillars
 * whose center X lies inside its bounds; pillar slices overflow up to
 * ⌊thickness/2⌋ blocks into the immediate neighbour (within the standard
 * 3×3 decoration window). Stairs are deferred to a later iteration —
 * minimum-spacing rules require ±40-block X data that exceeds single-chunk
 * scope.</p>
 *
 * <p>Wired by datapack: {@code data/dungeontrain/worldgen/configured_feature/track_bed.json}
 * → {@code .../placed_feature/track_bed.json} → three {@code
 * neoforge/biome_modifier/} JSONs (overworld / nether / end). All three
 * modifiers run when their dim's chunks generate — gating to a single
 * dimension would defeat respawn-into-Nether / respawn-into-End
 * ({@code RespawnDimensionEvents}), which spawns a train in the rolled dim
 * and expects the corridor to already be there at chunk generation. The
 * only top-level guard is {@link DungeonTrainWorldData#startsWithTrain()}:
 * worlds that opted out of the auto-train system get no track in any dim.</p>
 */
public class TrackBedFeature extends Feature<NoneFeatureConfiguration> {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * Highest chunk-Z that any train corridor can reach. Train origin is
     * always at world Z=0 ({@code TrainBootstrapEvents.onServerStarted}),
     * so the corridor spans Z=0..(width-1). Even a maxed-out
     * {@link CarriageDims#MAX_WIDTH}=32 corridor lands within chunks
     * cz ∈ {0, 1}. Used as a pure-arithmetic fast reject before any
     * SavedData lookup — keeps the per-chunk cost on the rejected ~99% of
     * overworld chunks down to a method call + two int comparisons.
     */
    private static final int MAX_CORRIDOR_CZ = (CarriageDims.MAX_WIDTH - 1) >> 4;

    /** Chunk rows past the corridor, either side, that can still write to the stairs beside it. */
    private static final int STAIRS_ROWS = 2;

    public TrackBedFeature() {
        super(NoneFeatureConfiguration.CODEC);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> ctx) {
        long genT0 = GenProfiler.t0();
        try {
            return placeInner(ctx);
        } finally {
            GenProfiler.add(GenProfiler.Bucket.TRACK_FEATURE, genT0);
        }
    }

    private boolean placeInner(FeaturePlaceContext<NoneFeatureConfiguration> ctx) {
        try {
            WorldGenLevel level = ctx.level();
            ChunkPos chunkPos = new ChunkPos(ctx.origin());

            // Fast Z-corridor prefilter — pure arithmetic, no SavedData.
            // Train always spawns at world Z=0 so the corridor is at most
            // {@link #MAX_CORRIDOR_CZ}+1 chunks wide on Z. Outside that
            // strip there's no possible corridor, regardless of the
            // per-world CarriageDims width. The rows just beside it only
            // repair the stairs there.
            if (chunkPos.z < -STAIRS_ROWS || chunkPos.z > MAX_CORRIDOR_CZ + STAIRS_ROWS) return false;
            // No X prefilter — the corridor extends in both directions on
            // X. The train spawn is centered (carriages from -halfBack to
            // +halfFront indices), and the player can look back along the
            // tracks to see them disappearing into the distance.

            // Reach the ServerLevel for SavedData lookup. WorldGenRegion
            // (the standard WorldGenLevel impl) wraps the ServerLevel under
            // generation — getLevel() returns it.
            ServerLevel serverLevel = level.getLevel();
            net.minecraft.server.MinecraftServer server = serverLevel.getServer();
            if (server == null) return false; // defensive — shouldn't happen post server init
            ServerLevel overworld = server.overworld();
            if (overworld == null) return false;

            DungeonTrainWorldData data = DungeonTrainWorldData.get(overworld);

            // Top-level opt-out: worlds with the auto-train system disabled
            // get no track in any dim. Otherwise track gen runs in whichever
            // of the three DT dims the chunk belongs to — RespawnDimensionEvents
            // may spawn a train in any of them on a death roll, and the
            // corridor has to exist there for the player to walk onto.
            if (!data.startsWithTrain()) return false;

            CarriageDims dims = data.dims();
            TrackGeometry g = TrackGeometry.from(dims, data.getTrainY());

            // Width-accurate Z reject — the coarse MAX_CORRIDOR_CZ prefilter above assumes the maxed-out
            // 32-wide corridor, so with the common width ≤ 16 the whole cz=1 strip still fell through to
            // the full pipeline. Every sub-generator below already no-ops for chunks that don't overlap
            // [trackZMin, trackZMax] (their own chunkMinZ/chunkMaxZ gates; overflow like pillar slices and
            // side-stairs is written INTO neighbours by the overlapping chunk's decoration window, never
            // generated FROM an outside chunk), so rejecting here is behaviour-identical — it just skips
            // those no-op calls AND the UpsideDownBand SavedData lookups below. The rows close enough to
            // write to a staircase go on to repair it, and do nothing else.
            boolean besideTrack = chunkPos.getMaxBlockZ() < g.trackZMin()
                || (games.brennan.dungeontrain.worldgen.BandEarlyOuts.ENABLED
                    && chunkPos.getMinBlockZ() > g.trackZMax());
            if (besideTrack && !StairsRepair.rowReaches(chunkPos.z, g)) return false;

            // Inside the upside-down band, its entry lead-in AND its exit crossfade the corridor is laid
            // AFTER the mirror/exit composition flips the column (WorldUpsideDownEvents →
            // TrackGenerator.layFlippedCorridor), so skip during-gen track laying for those chunks — the
            // mirror needs pristine terrain, would otherwise flip the rails into the ceiling, and an
            // upright during-gen corridor would render flipped / be clobbered by the post-pass composition.
            // Overworld-only (the band is overworld-only); a band/lead/exit-edge chunk defers its whole
            // corridor to the post-mirror lay, which covers all its columns.
            if (serverLevel.dimension().equals(Level.OVERWORLD)
                    && (UpsideDownBand.isInBandEntryLeadOrExit(overworld, chunkPos.getMinBlockX(), chunkPos.getMinBlockZ())
                        || UpsideDownBand.isInBandEntryLeadOrExit(overworld, chunkPos.getMaxBlockX(), chunkPos.getMinBlockZ()))) {
                return false;
            }

            if (besideTrack) {
                StairsRepair.afterChunk(level, serverLevel, chunkPos.x, chunkPos.z, g, /*tunneled*/ false);
                return true;
            }

            // Pillars first — the ground probe reads raw terrain at probeZ,
            // which becomes opaque (bed/rail) as soon as placeTracksForChunk
            // runs. Order matters.
            //
            // In the disintegration band the End islands are now stamped BEFORE this feature
            // (see track_bed_overworld.json feature order), so the ground probe rests pillars on
            // island tops; genuine-void columns are skipped by the void sentinel
            // (probeGroundYWorldgen). No eroded-core skip is needed any more — pillars (and the
            // tunnels carved through islands) are preserved from the void-erosion pass by the
            // corridor-footprint skip in WorldDisintegrationEvents.
            TrackGenerator.placePillarsAtWorldgen(level, serverLevel, dims, chunkPos.x, chunkPos.z, g);
            // Down-stairs precompute — must run BEFORE
            // placeTunnelSpaceAtWorldgen because the underground
            // qualification probe at ceilingY+1 reads inside the tunnel
            // template's Y-extent (bedY..bedY+13). After tunnel placement
            // the probe sees tunnel-stamped blocks (not underground
            // material) and reports false negatives everywhere a tunnel
            // just landed. Reservations + surface-Y probes happen here on
            // raw terrain; carving + stamping is deferred until after
            // tunnel placement so the bottom 3 stair rows (inside tunnel
            // template footprint) win over the tunnel template's air
            // cells.
            java.util.List<TrackGenerator.DownStairsTarget> downStairsTargets =
                TrackGenerator.precomputeDownStairsTargets(level, serverLevel, chunkPos.x, chunkPos.z, g);
            TrackGenerator.placeTracksForChunk(level, serverLevel, dims, chunkPos.x, chunkPos.z, g);
            // Tunnel space — single-phase per-column NBT placement (or
            // LegacyTunnelPaint fallback when NBTs missing). Underground
            // qualification reads at ceilingY+5, well above the bed/rails,
            // so order vs. tracks doesn't matter.
            boolean tunneled = TunnelGenerator.placeTunnelSpaceAtWorldgen(level, serverLevel, chunkPos.x, chunkPos.z, g);
            // Down-stairs placement — runs AFTER tunnel placement so the
            // bottom 3 stair rows overwrite tunnel-template airspace
            // cells that would otherwise clobber the stair stamp.
            TrackGenerator.placeDownStairsForTargets(level, serverLevel, downStairsTargets, g);
            // ...and put back any staircase this chunk's tunnels, trees or caves just wrote over, so the
            // result does not depend on which chunk generated first.
            StairsRepair.afterChunk(level, serverLevel, chunkPos.x, chunkPos.z, g, tunneled);
            return true;
        } catch (Throwable t) {
            LOGGER.error("[DungeonTrain] TrackBedFeature.place failed at chunk {}", ctx.origin(), t);
            return false;
        }
    }
}

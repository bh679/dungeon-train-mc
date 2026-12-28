package games.brennan.dungeontrain.worldgen.feature;

import games.brennan.dungeontrain.compat.DisabledModContent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import games.brennan.dungeontrain.worldgen.MixBand;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.track.TrackGeometry;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.tunnel.TunnelGeometry;
import games.brennan.dungeontrain.util.ThrottledLog;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import games.brennan.dungeontrain.world.StairsLocationData;
import games.brennan.dungeontrain.worldgen.Disintegration;
import games.brennan.dungeontrain.worldgen.DisintegrationBand;
import games.brennan.dungeontrain.worldgen.GenDeterminismLog;
import games.brennan.dungeontrain.worldgen.GenProfiler;
import games.brennan.dungeontrain.worldgen.LodGeneration;
import games.brennan.dungeontrain.worldgen.NetherBand;
import games.brennan.dungeontrain.worldgen.NetherCoreGeometry;
import games.brennan.dungeontrain.worldgen.NetherMountainTerrain;
import games.brennan.dungeontrain.worldgen.OthersideCore;
import games.brennan.dungeontrain.worldgen.WorldFloor;
import games.brennan.dungeontrain.worldgen.WorldGenCycle;
import games.brennan.dungeontrain.worldgen.density.NetherBandContext;
import games.brennan.dungeontrain.worldgen.density.NetherBandFloodednessDensityFunction;
import games.brennan.dungeontrain.worldgen.density.NetherCoreBiomes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.BiomeTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.VerticalAnchor;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.level.levelgen.placement.BiomeFilter;
import net.minecraft.world.level.levelgen.placement.HeightRangePlacement;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Worldgen feature for the <b>Nether transition band</b> (overworld, runs at
 * {@code top_layer_modification} before {@code track_bed}). The band's mountain BODY is no longer
 * stamped here — it is raised directly in the chunk generator's density router (see
 * {@code worldgen.density.NetherBandTerrainDensityFunction}), so vanilla surface rules
 * (grass/dirt/snow), trees, and structures land on it naturally. This post-process feature now only
 * does the two things that <em>cannot</em> be plain terrain noise:
 * <ul>
 *   <li>the netherrack <b>crossfade</b> — dithering the (real, noise-built) mountain surface to
 *       netherrack as the real-Nether core approaches ({@link NetherTransition#netherRamp});</li>
 *   <li>the ocean-entry <b>shore</b> ({@link #fillShoreColumn}).</li>
 * </ul>
 * The real-Nether <b>core</b> terrain itself — the column replaced with terrain sampled from the Nether
 * dimension's density router — is stamped earlier, at the end of {@code CARVERS}, by
 * {@link NetherCoreStamp}: the core decoration below spills into neighbouring chunks, and those must
 * already hold their Nether terrain when it lands or it is left floating once they are stamped.
 * Pure mountain-stage columns ({@code netherRamp == 0}) are left untouched — the noise built them.
 *
 * <p>On chunks that are <b>entirely core</b> (already stamped with netherrack/lava), the actual vanilla
 * {@code nether_wastes} configured features (fire, glowstone, springs, ores, mushrooms) are run over the
 * chunk ({@link #decorateCoreChunkWithNetherFeatures}, with the per-feature placement adapted to the
 * core by {@link #remapForCore}) so the core decorates exactly like the real Nether. Those columns are
 * also tagged {@code nether_wastes} by the biome-source mixin for Nether fog/ambient/music.</p>
 *
 * <p>Where the {@link DisintegrationBand} End band is active the End wins — those columns are
 * skipped (the density wrapper also yields there), so the two bands never double-stamp.</p>
 *
 * <p>All terrain writes go through the raw section path (the Sable-safe pattern, see
 * {@link DisintegrationFeature#place}).</p>
 */
public class NetherTransitionFeature extends Feature<NoneFeatureConfiguration> {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** One "decorated" line per core chunk was thousands per session; one summary per window (worker-thread safe). */
    private static final ThrottledLog DECORATED_LOG = new ThrottledLog(10_000);

    /** First-5 reporter for the decoration-context tripwire (should never fire post-#818). */
    private static final games.brennan.dungeontrain.util.LogFirstN CONTEXT_TRIPWIRE =
        new games.brennan.dungeontrain.util.LogFirstN(5);

    /** Nether-space Y mapped onto the track bed (the open Nether layer sits around here). */
    private static final int NETHER_CENTER_Y = NetherCoreGeometry.NETHER_CENTER_Y;
    /** Nether-space Y rows to sample for the core terrain. */
    private static final int NETHER_SAMPLE_Y_MIN = NetherCoreGeometry.NETHER_Y_SAMPLE_MIN;
    private static final int NETHER_SAMPLE_Y_MAX = NetherCoreGeometry.NETHER_Y_SAMPLE_MAX;
    /** X offset into the Nether so successive bands sample different (but continuous) terrain. Shared with
     *  the biome sampler ({@link NetherCoreBiomes#SAMPLE_OFFSET_X}) so terrain + biome + surface align. */
    private static final int NETHER_SAMPLE_OFFSET_X = NetherCoreBiomes.SAMPLE_OFFSET_X;

    /** Height above the bed at which a shore column is tall enough that {@code track_bed} will tunnel it,
     *  so the shore ramp need not hold its own train lane open (the only remaining user of this constant). */
    private static final int TUNNEL_CLEAR_HEIGHT = 14;
    /** Depth of the surface skin recoloured to netherrack across the crossfade. */
    private static final int SURFACE_SKIN_DEPTH = 4;
    /** Blocks of obsidian laid under the netherrack skin where it meets the overworld rock beneath. */
    private static final int OBSIDIAN_UNDERLAY_DEPTH = 1;
    /** Salt for the crossfade rock→netherrack dither (matches the old mountainMaterial dither). */
    private static final long CROSSFADE_DITHER_SALT = 0x9E3779B97F4A7C15L;
    /** Extra Z clearance on each side of the tunnel wall span. */
    private static final int CORRIDOR_MARGIN = 1;
    /** netherRamp at/above this is the real-Nether core (REPLACE); below it is the netherrack crossfade.
     *  Shared with the biome-source mixin via {@link WorldGenCycle#NETHER_CORE_THRESHOLD}. */
    private static final double CORE_THRESHOLD = WorldGenCycle.NETHER_CORE_THRESHOLD;

    // --- Shore (ocean-entry beach): a gentle natural ramp from the ocean floor up to the mountains. ---
    /** Minimum solid-sand body depth below the shore surface (extends down to the natural seabed when deeper). */
    private static final int SHORE_BODY_DEPTH = 8;
    /** Upward dune noise (blocks): broad swell over the base ~96-block feature size. */
    private static final double SHORE_NOISE_BROAD = 2.0;
    /** Upward ripple noise (blocks): finer features that break up the ramp's flat terraces (kept gentle). */
    private static final double SHORE_NOISE_FINE = 1.25;
    /** Frequency multiplier for the fine ripple octave (≈96/4 = 24-block features). */
    private static final double SHORE_NOISE_FINE_SCALE = 4.0;
    /** Salts for the two shore-dune octaves (distinct from the mountain + shore-skin salts). */
    private static final long SHORE_NOISE_SALT = 0x5EA5A11DBEA1L;
    private static final long SHORE_NOISE_FINE_SALT = 0x27D4EB2F165667C5L;
    /** Blocks above sea level the beach sand climbs onto the feathered mountain over an ocean entrance. */
    private static final int SHORE_SKIN_BAND = 6;
    /** Salt for the shore-skin sand→grass dither (distinct from the crossfade + jitter salts). */
    private static final long SHORE_SKIN_SALT = 0xC2B2AE3D27D4EB4FL;

    private static final Set<Heightmap.Types> WG_HEIGHTMAPS = EnumSet.of(
            Heightmap.Types.MOTION_BLOCKING,
            Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
            Heightmap.Types.OCEAN_FLOOR_WG,
            Heightmap.Types.WORLD_SURFACE_WG);

    private static final BlockState NETHERRACK = Blocks.NETHERRACK.defaultBlockState();
    private static final BlockState OBSIDIAN = Blocks.OBSIDIAN.defaultBlockState();
    private static final BlockState DEEPSLATE = Blocks.DEEPSLATE.defaultBlockState();
    /** Stone and the stone ores → their deepslate forms, for the core-ward half of the approach. */
    private static final java.util.Map<net.minecraft.world.level.block.Block, BlockState> DEEPSLATE_FORMS = java.util.Map.of(
            Blocks.STONE, DEEPSLATE,
            Blocks.COAL_ORE, Blocks.DEEPSLATE_COAL_ORE.defaultBlockState(),
            Blocks.IRON_ORE, Blocks.DEEPSLATE_IRON_ORE.defaultBlockState(),
            Blocks.COPPER_ORE, Blocks.DEEPSLATE_COPPER_ORE.defaultBlockState(),
            Blocks.GOLD_ORE, Blocks.DEEPSLATE_GOLD_ORE.defaultBlockState(),
            Blocks.REDSTONE_ORE, Blocks.DEEPSLATE_REDSTONE_ORE.defaultBlockState(),
            Blocks.LAPIS_ORE, Blocks.DEEPSLATE_LAPIS_ORE.defaultBlockState(),
            Blocks.DIAMOND_ORE, Blocks.DEEPSLATE_DIAMOND_ORE.defaultBlockState(),
            Blocks.EMERALD_ORE, Blocks.DEEPSLATE_EMERALD_ORE.defaultBlockState());
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    /** How far from a chunk's middle a staircase's west edge can be while it still reaches into the chunk. */
    private static final int WAYS_UP_WINDOW = 16;
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();

    public NetherTransitionFeature() {
        super(NoneFeatureConfiguration.CODEC);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> ctx) {
        long genT0 = GenProfiler.t0();
        try {
            return placeInner(ctx);
        } finally {
            GenProfiler.add(GenProfiler.Bucket.NETHER_FEATURE, genT0);
        }
    }

    private boolean placeInner(FeaturePlaceContext<NoneFeatureConfiguration> ctx) {
        try {
            WorldGenLevel level = ctx.level();
            ChunkPos cp = new ChunkPos(ctx.origin());
            ServerLevel serverLevel = level.getLevel();
            MinecraftServer server = serverLevel.getServer();
            if (server == null) return false;
            ServerLevel overworld = server.overworld();
            if (overworld == null) return false;

            long startX = NetherBand.startX(overworld);
            int chunkMinX = cp.getMinBlockX();
            if (startX == NetherBand.OFF) return false; // disabled (bands run both ways from the anchor)

            WorldGenCycle cycle = MixBand.cycleAt(overworld, cp.x, cp.z);   // mix zone: the chunk's picked band
            int seaLevel = overworld.getSeaLevel();

            // Resolve the End-band gate ONCE per chunk. DisintegrationBand.middleRampAt(overworld, wx)
            // internally calls startX(overworld) -> DungeonTrainWorldData.get(overworld) on EVERY call;
            // invoked per in-band column in the loop below, in clearCorridorClearance and in
            // isFullCoreChunk that was ~550 world-data lookups per chunk during a crossing. The gate
            // (does the End band exist for this world?) is constant per place() call, and the per-column
            // ramp is then the cheap, already-memoized cycle.endMiddleRamp(wx) — byte-identical result.
            boolean endBandActive = DisintegrationBand.startX(overworld) != DisintegrationBand.OFF;

            // The band front is edge-waved (NetherMountainTerrain#wavyX) per column, so a chunk within one
            // wave-shift of the band can have in-band columns; test the X range expanded by that margin.
            boolean anyHeight = false;
            int margin = NetherMountainTerrain.maxEdgeShift();
            for (int x = chunkMinX - margin; x <= chunkMinX + 15 + margin && !anyHeight; x++) {
                if (cycle.netherHeightRamp(x) > 0.0) anyHeight = true;
            }
            if (!anyHeight) return false;

            DungeonTrainWorldData data = DungeonTrainWorldData.get(overworld);
            CarriageDims dims = data.dims();
            TrackGeometry g = TrackGeometry.from(dims, data.getTrainY());
            TunnelGeometry tg = TunnelGeometry.from(g);
            int bedY = g.bedY();
            int railY = g.railY();
            int zMin = g.trackZMin();
            int zMax = g.trackZMax();
            long seed = data.getGenerationSeed();

            // Is THIS band's entrance over ocean? (Computed once per chunk from the natural surface at the band
            // start.) If so, the leading beach span is rendered as a gentle sand shore — a ramp out of the
            // shallows up to the mountains — instead of staying natural overworld.
            boolean oceanEntrance = isOceanEntrance(overworld, cycle.netherBandEntranceX(chunkMinX + 8),
                    g.trackCenterZ(), seaLevel);

            // Column bottoms are the world's floor, not the level's — the empty portal basement
            // under the bedrock is not terrain for this band to reshape.
            int minY = WorldFloor.bedrockY(level);
            int worldTop = level.getMaxBuildHeight() - 1;

            ChunkAccess chunk = level.getChunk(cp.x, cp.z);
            int chunkMinZ = cp.getMinBlockZ();

            // Per-world snapshot of the real-Nether biome sampler (all five biomes) for the core's
            // biome label / surface skin / decoration. Null only before the snapshot lands or on a
            // Nether-less world — then the core stays single-biome (nether_wastes / netherrack).
            NetherBandContext bandCtx = NetherBandContext.current();

            // Real-Nether density router (sampled like the End feature samples the End), translated onto
            // track level by the shared NetherCoreGeometry — the same geometry the band's Nether structures
            // site themselves into, so what we stamp and where a fortress stands can never disagree.
            //
            // The geometry owns the per-chunk cache of density profiles keyed by corner column (x,z): the
            // core columns share their 4 XZ cell corners across the whole chunk, so caching collapses the
            // ~16k router evaluations/chunk to the few hundred distinct corners — the dominant
            // Nether-crossing gen cost (see GenProfiler CORE_REPLACE). Scoped to this place() call.
            ServerLevel nether = server.getLevel(Level.NETHER);
            NetherCoreGeometry.Source netherCoreSource = NetherCoreGeometry.Source.resolve(server, bedY);
            NetherCoreGeometry coreGeom = netherCoreSource == null ? null : netherCoreSource.open(minY, worldTop);
            if (coreGeom != null && !coreGeom.isUsable()) coreGeom = null;


            // Per-column edge-waved X, computed once here for all 256 columns and reused by
            // clearCorridorClearance below (which otherwise recomputes the 4-octave wavyX noise for the
            // same corridor columns). Indexed (dx << 4) | dz.
            int[] wavyXCache = new int[256];

            boolean changed = false;
            for (int dx = 0; dx < 16; dx++) {
                int worldX = chunkMinX + dx;
                for (int dz = 0; dz < 16; dz++) {
                    int worldZ = chunkMinZ + dz;
                    // Evaluate the band at the edge-waved X (matched to the density router + biome source) so
                    // the leading/trailing front, the beach span and the crossfade all undulate together.
                    int wx = NetherMountainTerrain.wavyX(seed, worldX, worldZ);
                    wavyXCache[(dx << 4) | dz] = wx;
                    if (cycle.netherHeightRamp(wx) <= 0.0) continue;
                    // Precedence: the End band always wins — skip columns it owns.
                    if (endBandActive && cycle.endMiddleRamp(wx) > 0.0) continue;

                    double n = cycle.netherRamp(wx);
                    // Core columns were already stamped at the end of CARVERS (NetherCoreStamp) — before any
                    // chunk around them could be decorated — so nothing is left to do for them here.
                    boolean core = n >= CORE_THRESHOLD && coreGeom != null;
                    if (core) continue;
                    boolean inBeachSpan = cycle.isNetherBeachStage(wx);
                    // The beach stage exists ONLY where the band emerges from an ocean biome; otherwise it is
                    // SKIPPED — those columns stay natural overworld and the noise mountains pick up after the span.
                    if (inBeachSpan && !oceanEntrance) continue;
                    // Core-ward half of the approach: the mountain body turns to deepslate behind a wavy front.
                    // Before the crossfade skin + seams so those land on top of it.
                    if (!inBeachSpan) {
                        changed |= deepslateColumn(chunk, dx, dz, worldX, worldZ, minY, worldTop, seed,
                                cycle.netherDeepslateGap(wx), DeepslateFront.half(cycle.netherApproachLength()));
                    }
                    // Pure mountain-stage columns (n == 0, not the beach) are built entirely by the terrain-noise
                    // density wrapper — nothing to post-process here (so grass/trees/structures survive), EXCEPT
                    // the ocean shore-skin below.
                    boolean crossfade = !inBeachSpan && n > 0.0;
                    // Over an ocean entrance the feathered mountain rises out of sea level across the entry/exit
                    // fade, leaving a stony shoreline; recolour that low surface to beach sand. Only the fade
                    // zone (feather < 1) can be near sea level — the high interior + all land bands are skipped.
                    boolean shoreSkin = !inBeachSpan && !crossfade
                            && oceanEntrance && cycle.netherMountainFeather(wx) < 1.0;
                    if (!inBeachSpan && !crossfade && !shoreSkin) continue;
                    double beachProgress = inBeachSpan ? cycle.netherBeachProgress(wx) : 0.0;

                    boolean colChanged;
                    if (inBeachSpan) {
                        colChanged = fillShoreColumn(chunk, dx, dz, worldX, worldZ, bedY, railY, zMin, zMax, tg,
                                minY, worldTop, seaLevel, seed, beachProgress);
                    } else if (crossfade) {
                        // A Deeper Dark pass fades to sculk over deepslate; its core is copied whole from the
                        // Otherside, whose own walls close it, so the Nether-density face cover is skipped.
                        boolean otherside = NetherCoreStamp.isOthersideColumn(bandCtx, worldX, worldZ);
                        colChanged = recolorCrossfadeColumn(chunk, dx, dz, worldX, worldZ, minY, worldTop, n, seed,
                                otherside ? CrossfadeSkin.OTHERSIDE : CrossfadeSkin.NETHER);
                        if (coreGeom != null && NetherRockCover.isCoreWall(cycle::isNetherCore, wx)) {
                            colChanged |= otherside
                                    ? coverOthersideFacingFace(chunk, dx, dz, worldX, worldZ, seed, cycle,
                                            endBandActive, bandCtx, bedY, minY, worldTop)
                                    : coverCoreFacingFace(chunk, dx, dz, worldX, worldZ, seed, cycle, coreGeom,
                                            endBandActive);
                        }
                    } else {
                        colChanged = recolorShoreSkinColumn(chunk, dx, dz, worldX, worldZ, bedY, railY, zMin, zMax, tg,
                                minY, worldTop, seaLevel, seed);
                    }
                    changed |= colChanged;
                }
            }

            // Decorate the real-Nether core with the actual vanilla Nether features (fire, glowstone,
            // springs, ores, mushrooms). Only chunks whose every column is core get it — the core biome
            // is nether_wastes there (so each feature's biome filter passes) and the terrain is netherrack
            // (so the features land correctly).
            boolean fullCore = isFullCoreChunk(cycle, coreGeom, chunkMinX, endBandActive);

            // Determinism tripwire — should be unreachable since #818 publishes the band context on
            // LevelEvent.Load (before any chunk gen). If a band chunk ever generates while the
            // snapshot or the Nether level is unavailable, decorating it would use a
            // timing-dependent fallback biome list, i.e. NON-deterministic decoration. A
            // reproducibly bald core chunk beats a randomly decorated one, so skip decoration and
            // shout: the log line, not the skip, is the point.
            if (fullCore && (bandCtx == null || bandCtx.netherCoreBiomes() == null)) {
                CONTEXT_TRIPWIRE.error(LOGGER,
                    "[DungeonTrain] band chunk " + cp + " reached decoration with no NetherBandContext"
                        + " snapshot (bandCtxNull=" + (bandCtx == null) + ") — skipping core decoration"
                        + " for determinism; indicates a context-publish regression (see #818)",
                    null);
                fullCore = false;
            }

            if (GenDeterminismLog.ENABLED) {
                GenDeterminismLog.log("core", "chunk=(%d,%d) bandCtxNull=%b ncbNull=%b netherLvlNull=%b fullCore=%b bedY=%d genSeed=%016x",
                        cp.x, cp.z, bandCtx == null, bandCtx == null || bandCtx.netherCoreBiomes() == null,
                        nether == null, fullCore, bedY, seed);
            }

            // Prime heightmaps before decoration so the vanilla nether features see the real surface (the
            // core itself was stamped back at CARVERS, so this runs whenever the chunk is decorated).
            // On non-core chunks (no decoration) the terminal primeHeightmaps below produces the final
            // heightmaps, so skip this pass there.
            if (fullCore) Heightmap.primeHeightmaps(chunk, WG_HEIGHTMAPS);

            if (fullCore) {
                long decoT0 = GenProfiler.t0();       // the pass DH's LOD generator threads pay for (sub-portion of NETHER_FEATURE)
                decorateCoreChunkWithNetherFeatures(level, ctx.chunkGenerator(), server, cp, bedY, bandCtx);
                GenProfiler.add(GenProfiler.Bucket.NETHER_DECO, decoT0);
                changed = true;   // decoration writes through the level; the heightmaps must be re-primed
            }

            // Clearance guarantee (runs LAST, for every in-band corridor column — including the
            // pure-mountain chunks the terrain loop skipped, and after decoration so a feature dropped
            // into the lane is removed too): clears the train's airspace of any solid netherrack/stone the
            // later track_bed wouldn't carve, so the tunnel/viaduct ride space is never blocked.
            // The stairs on the line's -Z side stand in the next chunk over, which may be decorated after them.
            List<StairsLocationData.Box> waysUp = StairsLocationData.get(level.getLevel())
                    .near(chunkMinX + 8, WAYS_UP_WINDOW);
            changed |= clearCorridorClearance(chunk, cycle, endBandActive, wavyXCache, chunkMinX, chunkMinZ,
                    bedY, railY, zMin, zMax, tg, minY, worldTop, waysUp);

            // Survival sweep (after the clearance, which can also cut a plant's support): drop decoration
            // that a later neighbour's feature undermined anywhere in this chunk's 3x3 region — e.g. a
            // brimstone bud whose netherrack floor a basalt_deltas blob turned to basalt.
            if (fullCore) {
                final boolean endActive = endBandActive;
                NetherCoreSurvivalSweep.sweep(level, cp, coreGeom.minCoreY() - 1, coreGeom.maxCoreY() + 2,
                        x -> cycle.isNetherCore(x) && !(endActive && cycle.endMiddleRamp(x) > 0.0),
                        (x, y, z) -> isTrackBlock(z, y, bedY, railY, zMin, zMax, tg));
            }

            if (!changed) return false;
            Heightmap.primeHeightmaps(chunk, WG_HEIGHTMAPS);
            chunk.setUnsaved(true);
            return true;
        } catch (Throwable t) {
            LOGGER.error("[DungeonTrain] NetherTransitionFeature.place failed at chunk {}", ctx.origin(), t);
            return false;
        }
    }

    /**
     * Clearance guarantee for the train's ride space across the whole Nether-band corridor.
     *
     * <p>{@code track_bed}'s tunnel carve only acts on columns that qualify as "underground"
     * ({@link games.brennan.dungeontrain.tunnel.TunnelGenerator#isColumnUndergroundWorldgen} probes
     * at {@code ceilingY+1}; extended mode only reaches {@code bedY+7}). A column whose terrain pokes
     * into the lower clearance ({@code bedY+1..bedY+6}, where the train body sits) but is open above
     * is never carved, leaving a netherrack (core) / stone (mountain transition) stub in the train's
     * path. This pass removes those stubs.</p>
     *
     * <p>Bounded to {@code bedY+1 .. ceilingY-1} — strictly below the {@code ceilingY+1} qualification
     * probe, so it never suppresses a genuine tunnel — and to the airspace Z span
     * ({@code airMinZ..airMaxZ}), so the tunnel walls ({@code wallMinZ/wallMaxZ}) survive: a real
     * tunnel keeps its walls while a lava viaduct stays open. Only solid cells are cleared
     * ({@link ColumnWriter#isSolidGround}); air and lava (which sits well below the bed) are left
     * alone, and the bed/rails and any staircase already standing ({@code waysUp}) are preserved.
     * Returns whether any block was cleared.</p>
     */
    private boolean clearCorridorClearance(ChunkAccess chunk, WorldGenCycle cycle, boolean endBandActive,
                                           int[] wavyXCache, int chunkMinX, int chunkMinZ, int bedY, int railY,
                                           int zMin, int zMax, TunnelGeometry tg, int minY, int worldTop,
                                           List<StairsLocationData.Box> waysUp) {
        int zClearMin = Math.max(chunkMinZ, tg.airMinZ());
        int zClearMax = Math.min(chunkMinZ + 15, tg.airMaxZ());
        if (zClearMin > zClearMax) return false;                  // corridor not in this chunk's Z span
        int yBot = Math.max(minY, bedY + 1);
        int yTop = Math.min(worldTop, tg.ceilingY() - 1);         // below the bedY+10 qualification probe
        if (yBot > yTop) return false;

        ColumnWriter w = new ColumnWriter(chunk);
        boolean changed = false;
        for (int dx = 0; dx < 16; dx++) {
            for (int worldZ = zClearMin; worldZ <= zClearMax; worldZ++) {
                int dz = worldZ - chunkMinZ;
                // Band membership is edge-waved per column (matched to place()'s main loop). The waved X
                // was already computed for every column in place() — reuse it instead of re-running the
                // 4-octave wavyX noise here.
                int wx = wavyXCache[(dx << 4) | dz];
                if (cycle.netherHeightRamp(wx) <= 0.0) continue;            // not in the band at this column
                if (endBandActive && cycle.endMiddleRamp(wx) > 0.0) continue; // End owns this column
                for (int y = yBot; y <= yTop; y++) {
                    if (isTrackBlock(worldZ, y, bedY, railY, zMin, zMax, tg)) continue;
                    if (!w.isSolidGround(dx, y, dz)) continue;    // leave air / lava; clear solid stubs only
                    if (isWayUp(waysUp, chunkMinX + dx, y, worldZ)) continue;
                    w.set(dx, y, dz, AIR);
                    changed = true;
                }
            }
        }
        return changed;
    }

    /**
     * True when every column of this chunk is a real-Nether core column (and the Nether router is
     * available to have stamped it) — and none is owned by the End band. Only such chunks get the
     * vanilla Nether feature pass, so decoration never bleeds onto the netherrack crossfade or the
     * green mountains flanking the core.
     */
    private static boolean isFullCoreChunk(WorldGenCycle cycle, NetherCoreGeometry coreGeom,
                                           int chunkMinX, boolean endBandActive) {
        if (coreGeom == null) return false;
        // The core boundary is edge-waved per Z (NetherMountainTerrain#wavyX, ±maxEdgeShift), so require the
        // core to extend a wave-margin past the chunk on both X sides — then EVERY column's waved X is core,
        // and the vanilla Nether decoration never bleeds onto the crossfade/mountains.
        int margin = NetherMountainTerrain.maxEdgeShift();
        for (int worldX = chunkMinX - margin; worldX <= chunkMinX + 15 + margin; worldX++) {
            if (!cycle.isNetherCore(worldX)) return false;
            if (endBandActive && cycle.endMiddleRamp(worldX) > 0.0) return false;
        }
        return true;
    }

    /**
     * Run the real Nether decoration features over this (fully-core) chunk — the exact vanilla configured
     * features that decorate the real Nether. The chunk's biome(s) are sampled the same way the world is
     * labelled ({@link #coreChunkBiomes}), so a chunk in a crimson forest gets crimson fungi, a warped
     * forest gets warped fungi, soul sand valley gets soul fire + fossils, basalt deltas gets basalt
     * pillars + deltas, plus the shared fire/glowstone/springs/ores. We resolve each biome's
     * {@link net.minecraft.world.level.biome.BiomeGenerationSettings#features() per-step placed-feature
     * lists} and place each one ourselves (mirroring {@code ChunkGenerator.applyBiomeDecoration}'s
     * per-{@code GenerationStep} order + seeding via {@link WorldgenRandom#setDecorationSeed}/
     * {@link WorldgenRandom#setFeatureSeed}); a feature shared by several biomes is placed once per step.
     * Two adaptations are needed because we run the Nether's features inside an Overworld chunk — see
     * {@link #remapForCore}. Same invoke-a-vanilla-feature technique as {@link DisintegrationFeature}'s
     * {@code Feature.CHORUS_PLANT.place}. Each feature is isolated in a try/catch so one bad placement
     * can never abort worldgen.
     *
     * <p>A vanilla ({@code minecraft:}) core biome places only vanilla and Dungeon Train features — see
     * {@link NetherCoreFeatureFilter}. Other mods add their own ores to the vanilla Nether biomes, and the
     * vanilla-style band must look like the vanilla Nether. BetterNether core biomes keep their full list, minus the ores
     * DT has turned off ({@link DisabledModContent}).</p>
     *
     * <p><b>LOD-lite:</b> on a Distant Horizons generator thread ({@link LodGeneration#liteDecoration()})
     * only the silhouette steps ({@link LodGeneration#LOD_VISIBLE_STEPS}) are placed. A skipped feature
     * still consumes its {@code featureIndex}, so every kept feature is seeded exactly as in the full
     * pass — the LOD's fungi and pillars stand where the real chunk's will; only the sub-block detail
     * (ores, glowstone, fire, mushrooms, springs) is absent from the never-saved LOD chunk.</p>
     */
    private void decorateCoreChunkWithNetherFeatures(WorldGenLevel level, ChunkGenerator generator,
                                                     MinecraftServer server, ChunkPos cp, int bedY,
                                                     NetherBandContext bandCtx) {
        List<Holder<Biome>> biomes = coreChunkBiomes(server, cp, bandCtx);
        if (biomes.isEmpty()) return; // no biome resolvable (data pack stripped?) — never fail worldgen
        // Decoration in here never replaces a standing block (StandingBlockKeep) and never lands on the roof.
        NetherCoreDecoration.begin(coreTopY(bandCtx, cp, bedY));
        try {
            placeCoreFeatures(level, generator, cp, bedY, bandCtx, biomes);
        } finally {
            NetherCoreDecoration.end();
        }
    }

    private void placeCoreFeatures(WorldGenLevel level, ChunkGenerator generator, ChunkPos cp, int bedY,
                                   NetherBandContext bandCtx, List<Holder<Biome>> biomes) {

        // The sampled core terrain occupies this world-Y band (same mapping NetherCoreStamp uses);
        // retarget the Nether features' (y0..128-calibrated) height ranges onto it so they hit the rock.
        // A Deeper Dark core is the whole Otherside slab instead (its features are calibrated to y0..128 too).
        boolean otherside = NetherCoreStamp.isOthersideColumn(bandCtx, cp.getMiddleBlockX(), cp.getMiddleBlockZ());
        int coreBottom = otherside ? OthersideCore.slabBottom(bedY) : bedY + (NETHER_SAMPLE_Y_MIN - NETHER_CENTER_Y);
        int coreTop = coreTopY(bandCtx, cp, bedY);
        BlockPos origin = cp.getWorldPosition(); // chunk min corner; placement modifiers spread/raise from here
        WorldgenRandom random = new WorldgenRandom(new XoroshiroRandomSource(level.getSeed()));
        long decoSeed = random.setDecorationSeed(level.getSeed(), origin.getX(), origin.getZ());
        CoreBiomeFilter.ColumnBiomes columnBiomes = columnBiomes(bandCtx);

        int maxSteps = 0;
        for (Holder<Biome> b : biomes) {
            maxSteps = Math.max(maxSteps, b.value().getGenerationSettings().features().size());
        }
        boolean lite = LodGeneration.liteDecoration();
        int featureIndex = 0;
        int placed = 0;
        int skipped = 0;
        int lodSkipped = 0;
        for (int step = 0; step < maxSteps; step++) {
            boolean lodVisibleStep = !lite || LodGeneration.isLodVisibleStep(step);
            Set<PlacedFeature> placedThisStep = new HashSet<>(); // a feature shared by biomes runs once/step
            for (Holder<Biome> biome : biomes) {
                List<HolderSet<PlacedFeature>> steps = biome.value().getGenerationSettings().features();
                if (step >= steps.size()) continue;
                String biomeNamespace = namespaceOf(biome);
                for (Holder<PlacedFeature> holder : steps.get(step)) {
                    // Skipped before it takes a seed index, so the vanilla band seeds like a mod-free world.
                    if (!NetherCoreFeatureFilter.allowed(biomeNamespace, namespaceOf(holder))) {
                        skipped++;
                        continue;
                    }
                    PlacedFeature pf = holder.value();
                    if (!placedThisStep.add(pf)) continue;
                    int seedIndex = featureIndex++;          // consumed even when LOD-lite skips: seeds stay identical
                    // Disabled mods' ores (BetterEnd's, BoP's) are off in DT; BetterNether's are kept. The decoration veto that keeps them out everywhere else
                    // reads the feature's registry id, which remapForCore's copy no longer has, so it's asked
                    // here. After the seed index, so every other feature keeps its seed.
                    // The track is skipped here as well: the chunk's own track_bed lays it after this feature.
                    ResourceLocation id = holder.unwrapKey().map(ResourceKey::location).orElse(null);
                    if (NetherCoreFeatureFilter.isTrack(id) || DisabledModContent.isDisabledOreFeature(id)) {
                        skipped++;
                        continue;
                    }
                    if (!lodVisibleStep) {
                        lodSkipped++;
                        continue;
                    }
                    random.setFeatureSeed(decoSeed, seedIndex, step);
                    try {
                        if (remapForCore(pf, coreBottom, coreTop, columnBiomes).place(level, generator, random, origin)) {
                            placed++;
                        }
                    } catch (Throwable t) {
                        LOGGER.error("[DungeonTrain] Nether-core feature placement failed at chunk {}", cp, t);
                    }
                }
            }
        }
        long decorated = DECORATED_LOG.record().orElse(0L);
        if (decorated > 0) {
            LOGGER.debug("[DungeonTrain] Decorated {} Nether core chunk(s) in last {}s; latest {} with {} biome(s) "
                            + "({}/{} features placed, {} non-vanilla skipped, lodLite={} ({} below LOD scale skipped), band y{}..{})",
                    decorated, DECORATED_LOG.intervalSeconds(),
                    cp, biomes.size(), placed, featureIndex, skipped, lite, lodSkipped, coreBottom, coreTop);
        }
        if (GenDeterminismLog.ENABLED) {
            StringBuilder biomeKeys = new StringBuilder();
            for (Holder<Biome> b : biomes) {
                if (biomeKeys.length() > 0) biomeKeys.append('+');
                biomeKeys.append(b.unwrapKey().map(k -> k.location().getPath()).orElse("?"));
            }
            GenDeterminismLog.log("deco", "chunk=(%d,%d) biomes=%s decoSeed=%016x featureCount=%d placed=%d bedY=%d",
                    cp.x, cp.z, biomeKeys, decoSeed, featureIndex, placed, bedY);
        }
    }

    /**
     * Top world Y of the stamped core slab over this chunk — the Nether band's roof (the Otherside's bedrock
     * roof in a Deeper Dark pass). The feature pass is retargeted up to here, and nothing it writes may land above.
     */
    private static int coreTopY(NetherBandContext bandCtx, ChunkPos cp, int bedY) {
        boolean otherside = NetherCoreStamp.isOthersideColumn(bandCtx, cp.getMiddleBlockX(), cp.getMiddleBlockZ());
        return otherside ? OthersideCore.slabTop(bedY) : NetherCoreGeometry.coreTopY(bedY);
    }

    /**
     * The distinct real-Nether biomes covering this core chunk — sampled at the four corners + centre via
     * the same {@link NetherCoreBiomes} the world label uses, so the features match the labelled biome.
     * Falls back to {@code nether_wastes} when the band snapshot or Nether dimension is unavailable.
     */
    private static List<Holder<Biome>> coreChunkBiomes(MinecraftServer server, ChunkPos cp, NetherBandContext bandCtx) {
        Set<Holder<Biome>> out = new LinkedHashSet<>();
        if (bandCtx != null && bandCtx.netherCoreBiomes() != null) {
            NetherCoreBiomes ncb = bandCtx.netherCoreBiomes();
            int x0 = cp.getMinBlockX(), z0 = cp.getMinBlockZ(), x1 = cp.getMaxBlockX(), z1 = cp.getMaxBlockZ();
            int[][] pts = {{x0, z0}, {x1, z0}, {x0, z1}, {x1, z1}, {(x0 + x1) >> 1, (z0 + z1) >> 1}};
            for (int[] p : pts) {
                Holder<Biome> b = ncb.biomeAt(p[0], p[1], bandCtx.netherLookAt(p[0], p[1]));
                if (b != null) out.add(b);
            }
        }
        if (out.isEmpty()) {
            // Loud, not silent: post-#818 the caller's tripwire guarantees a live snapshot here, so an
            // empty sample means the sampler itself returned null biomes — worth 5 log lines, because a
            // run-varying fallback list would shift every feature seed in the chunk (determinism bug).
            CONTEXT_TRIPWIRE.error(LOGGER,
                "[DungeonTrain] coreChunkBiomes at " + cp + " resolved no biomes from the band snapshot"
                    + " — falling back to nether_wastes-only decoration",
                null);
            try {
                out.add(server.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.NETHER_WASTES));
            } catch (Throwable ignored) {
                // no nether_wastes (data pack stripped?) — leave empty; caller skips decoration
            }
        }
        return new ArrayList<>(out);
    }

    /**
     * Per-column core biome for this chunk's decoration — the same sample the world label and surface skin
     * use ({@link NetherCoreStamp#coreBiomeKeyAt}), memoised for the pass. {@code null} without a band
     * snapshot, so the fallback path keeps decorating every column.
     */
    private static CoreBiomeFilter.ColumnBiomes columnBiomes(NetherBandContext bandCtx) {
        if (bandCtx == null || bandCtx.netherCoreBiomes() == null) return null;
        NetherCoreBiomes ncb = bandCtx.netherCoreBiomes();
        NetherCoreBiomes.SampleMemo samples = new NetherCoreBiomes.SampleMemo();
        return new CoreBiomeFilter.ColumnBiomes(
                (x, z) -> ncb.biomeAt(x, z, bandCtx.netherLookAt(x, z), samples));
    }

    /** Registry namespace of a holder's key, or {@code null} for an unkeyed (direct) holder. */
    private static String namespaceOf(Holder<?> holder) {
        return holder.unwrapKey().map(k -> k.location().getNamespace()).orElse(null);
    }

    /**
     * Adapt a vanilla {@code nether_wastes} {@link PlacedFeature} so it actually decorates our
     * Overworld-embedded core:
     * <ol>
     *   <li>swap the {@code minecraft:biome} ({@link BiomeFilter}) modifier for a {@link CoreBiomeFilter}
     *       — vanilla's needs a registered "top feature" and would otherwise throw
     *       ({@code IllegalStateException: Tried to biome check an unregistered feature}) under the
     *       no-biome-check {@link PlacedFeature#place} path. The swap keeps each feature in the columns
     *       whose core biome lists it, so a mixed chunk's biomes don't decorate each other's floors (with
     *       {@code columnBiomes == null} it is simply dropped);</li>
     *   <li>retarget any {@link HeightRangePlacement} to the core's real world-Y band — the Nether's
     *       native ranges are calibrated for the Nether's {@code y0..128}, so left alone they scatter
     *       across the whole Overworld column ({@code y-64..255}) and miss the thin core, leaving it
     *       bare. The features' own block predicates still pick valid spots within the band (fire on
     *       floors, glowstone on ceilings, ores in rock).</li>
     * </ol>
     * Returns the original feature unchanged if it has neither modifier.
     */
    private static PlacedFeature remapForCore(PlacedFeature pf, int coreBottom, int coreTop,
                                              CoreBiomeFilter.ColumnBiomes columnBiomes) {
        List<PlacementModifier> out = new ArrayList<>(pf.placement().size());
        boolean changed = false;
        for (PlacementModifier m : pf.placement()) {
            if (m instanceof BiomeFilter) {
                if (columnBiomes != null) out.add(CoreBiomeFilter.listing(pf, columnBiomes));
                changed = true;                                  // per-column core biome gate
            } else if (m instanceof HeightRangePlacement) {
                out.add(HeightRangePlacement.uniform(
                        VerticalAnchor.absolute(coreBottom), VerticalAnchor.absolute(coreTop)));
                changed = true;                                  // retarget onto the core band
            } else {
                out.add(m);
            }
        }
        return changed ? new PlacedFeature(pf.feature(), out) : pf;
    }

    /**
     * Crossfade ({@code 0 < n < 1}): the mountain body is already real terrain (built by the density
     * wrapper) with vanilla grass/dirt/stone on top, so this only DITHERS the existing surface skin to
     * netherrack as the real-Nether core approaches — turning the green mountain increasingly red over
     * the {@code coreFade} span. It reads the actual chunk heightmap top (which already reflects the
     * raised terrain at {@code top_layer_modification}) and recolours the top {@link #SURFACE_SKIN_DEPTH}
     * solid blocks where the coherent dither falls under {@code n}; everything below stays natural stone
     * (the one-block face the core looks at is covered separately by {@link #coverCoreFacingFace}).
     * No {@code MountainNoise}/palette recompute is needed. Under every netherrack cell that sits on
     * overworld rock, that rock becomes {@link #OBSIDIAN_UNDERLAY_DEPTH} block(s) of obsidian — a seam
     * between the red skin and the grey stone that follows the dither exactly.
     *
     * <p>It also <b>drains worldgen water</b> from the column (aquifer pools, springs, surface lakes):
     * the recoloured skin is only the top few blocks, so the mountain body underneath is still overworld
     * terrain and {@code aquifers_enabled} can leave water in it. The real Nether is bone-dry, so any
     * water in the netherrack crossfade is replaced with air — except inside the mountain's lush caves,
     * which keep their pools and aquifer lakes as in a vanilla lush cave (outside the track's dry corridor). This runs during chunk generation (no
     * fluid-cascade hazard) and only for crossfade columns — overworld gaps, the green approach mountains,
     * the ocean beach/shore and the End band all keep their water. The Nether core needs no drain: its
     * whole band is already overwritten with netherrack/lava/air by {@link NetherCoreStamp}.</p>
     */
    private boolean recolorCrossfadeColumn(ChunkAccess chunk, int dx, int dz, int worldX, int worldZ,
                                           int minY, int worldTop, double n, long seed, CrossfadeSkin skin) {
        int top = Math.max(minY, Math.min(worldTop, chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, dx, dz)));
        ColumnWriter w = new ColumnWriter(chunk);
        boolean changed = false;
        int floor = Math.max(minY, top - SURFACE_SKIN_DEPTH + 1);
        for (int y = top; y >= floor; y--) {
            double dither = Disintegration.coherentNoise(seed ^ CROSSFADE_DITHER_SALT, worldX, y, worldZ);
            if (dither >= n) continue;                 // keep the natural mountain surface in this cell
            if (!w.isSolidGround(dx, y, dz)) continue; // only recolour existing solid ground (never air/fluid)
            w.set(dx, y, dz, skin.surface(seed, worldX, y, worldZ));
            changed = true;
        }
        // Obsidian underlay: the rock directly beneath each netherrack skin cell. Scans one block past the
        // skin floor so the lowest skin row gets its underlay too; stops at anything that isn't overworld
        // rock (air, fluid, bedrock, track, structures, Nether blocks — and the netherrack itself).
        for (int y = top; y >= floor; y--) {
            if (!skin.isSurface(w.state(dx, y, dz))) continue;
            for (int d = 1; d <= OBSIDIAN_UNDERLAY_DEPTH; d++) {
                int uy = y - d;
                if (uy < minY || !NetherRockCover.isOverworldRock(w.state(dx, uy, dz))) break;
                w.set(dx, uy, dz, skin.underlay());
                changed = true;
            }
        }
        // Drain any worldgen water in the column. Scan from the motion-blocking surface (the top of any
        // water) down to the build floor; only water cells are cleared, so solid terrain is untouched.
        // Lush caves inside the mountain keep their pools and lakes, away from the track (a pool over the
        // track tunnel would be left floating above the rails). Their water can't flow into the core
        // (FlowingFluidNetherCoreMixin), and a cell facing the core is sealed by coverCoreFacingFace.
        boolean keepLushWater = !NetherBandFloodednessDensityFunction.inTrackDryCorridor(worldZ);
        int waterTop = Math.min(worldTop, chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, dx, dz));
        for (int y = waterTop; y >= minY; y--) {
            if (!w.isWater(dx, y, dz)) continue;
            if (keepLushWater && isLushCave(chunk, worldX, y, worldZ)) continue;
            w.set(dx, y, dz, AIR);
            changed = true;
        }
        return changed;
    }

    /** Whether the chunk's biome at this block is lush caves (the mountain interior's cave label). */
    private static boolean isLushCave(ChunkAccess chunk, int worldX, int worldY, int worldZ) {
        return chunk.getNoiseBiome(QuartPos.fromBlock(worldX), QuartPos.fromBlock(worldY), QuartPos.fromBlock(worldZ))
                .is(Biomes.LUSH_CAVES);
    }

    /**
     * What a crossfade column's surface dithers to as the core nears, and the seam laid under it: netherrack
     * over obsidian into a Nether, sculk and sculk stone over deepslate into the Deeper Dark.
     */
    enum CrossfadeSkin {
        NETHER, OTHERSIDE;

        private static final long SCULK_MIX_SALT = 0x5C01_7D33_0E5AL;
        private static final BlockState SCULK = Blocks.SCULK.defaultBlockState();

        BlockState surface(long seed, int x, int y, int z) {
            if (this == NETHER) return NETHERRACK;
            return Disintegration.coherentNoise(seed ^ SCULK_MIX_SALT, x, y, z) < 0.55 ? SCULK : OthersideCore.sculkStone();
        }

        boolean isSurface(BlockState state) {
            if (this == NETHER) return state.is(Blocks.NETHERRACK);
            return state.is(Blocks.SCULK) || state.is(OthersideCore.sculkStone().getBlock());
        }

        BlockState underlay() {
            return this == NETHER ? OBSIDIAN : DEEPSLATE;
        }
    }

    /**
     * Turn the column's stone (and stone ores) to deepslate where {@link DeepslateFront} says so — the half
     * of the approach nearer the core, behind a wobbling front. Reads the ocean-floor heightmap top so the
     * scan stops at the surface; skips the column outright on the far side of the front.
     */
    private boolean deepslateColumn(ChunkAccess chunk, int dx, int dz, int worldX, int worldZ,
                                    int minY, int worldTop, long seed, int gap, int half) {
        if (!DeepslateFront.mayApply(gap, half)) return false;
        int top = Math.max(minY, Math.min(worldTop, chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, dx, dz)));
        ColumnWriter w = new ColumnWriter(chunk);
        boolean changed = false;
        for (int y = top; y >= minY; y--) {
            BlockState form = DEEPSLATE_FORMS.get(w.state(dx, y, dz).getBlock());
            if (form == null) continue;
            if (!DeepslateFront.isDeepslate(seed, gap, half, worldX, y, worldZ)) continue;
            w.set(dx, y, dz, form);
            changed = true;
        }
        return changed;
    }

    /** Upward beach-dune height (blocks) at a column: broad swell + finer ripples, the SAME coherent field
     *  the shore ramp and the shore skin both add to their base, so the two stay continuous at the seam.
     *  Uses SMOOTH (non-ridged) noise so the dunes are soft rolling mounds, not sharp ridges. */
    private static double shoreDuneHeight(long seed, int worldX, int worldZ) {
        double broad = MountainNoise.smooth01(seed ^ SHORE_NOISE_SALT, worldX, worldZ);                 // [0,1]
        double fine = MountainNoise.smooth01(seed ^ SHORE_NOISE_FINE_SALT,
                worldX * SHORE_NOISE_FINE_SCALE, worldZ * SHORE_NOISE_FINE_SCALE);                       // [0,1]
        return broad * SHORE_NOISE_BROAD + fine * SHORE_NOISE_FINE;                                      // [0, BROAD+FINE]
    }

    /**
     * Shore skin ({@code n == 0}, ocean entrance, in the entry/exit fade): the feathered mountains rise
     * out of sea level over former ocean, and vanilla paints that near-waterline surface as a stony/gravel
     * shore in the forced highland biome — a STONE BAND between the sand beach and the green mountain. This
     * recolours the near-sea-level surface to {@link BeachPalette} sand (within {@link #SHORE_SKIN_BAND}
     * blocks of sea level, with a coherent dither for an irregular sand→grass line) AND adds the same
     * upward {@link #shoreDuneHeight} dunes the shore ramp uses, so the low mountain isn't flat terraces and
     * stays continuous with the beach. Upward-only (never digs), skips the train lane, leaves grass above
     * the band — geometry elsewhere is untouched.
     */
    private boolean recolorShoreSkinColumn(ChunkAccess chunk, int dx, int dz, int worldX, int worldZ,
                                           int bedY, int railY, int zMin, int zMax, TunnelGeometry tg,
                                           int minY, int worldTop, int seaLevel, long seed) {
        int top = Math.max(minY, Math.min(worldTop, chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, dx, dz)));
        if (top > seaLevel + SHORE_SKIN_BAND) return false;          // a normal grassy mountain up here
        // 1 at/below sea level, fading to 0 at the top of the band → an irregular, natural sand line.
        double sandiness = (double) (seaLevel + SHORE_SKIN_BAND - top) / SHORE_SKIN_BAND;
        if (MountainNoise.height01(seed ^ SHORE_SKIN_SALT, worldX, worldZ) >= sandiness) return false;
        ColumnWriter w = new ColumnWriter(chunk);
        boolean changed = false;
        // Pile up sand dunes (same coherent field as the shore ramp) to break the flat low-relief terraces.
        int duneTop = Math.min(worldTop, top + (int) Math.round(shoreDuneHeight(seed, worldX, worldZ)));
        for (int y = top + 1; y <= duneTop; y++) {
            if (isTrackBlock(worldZ, y, bedY, railY, zMin, zMax, tg)) continue;
            if (y > bedY && inCorridorLane(worldZ, tg)) continue;     // keep the train lane clear
            if (!w.isAir(dx, y, dz)) continue;                        // only build into open air above the surface
            w.set(dx, y, dz, BeachPalette.surfaceBlock(duneTop - y, Disintegration.coherentNoise(seed, worldX, y, worldZ)));
            changed = true;
        }
        // Recolour the surface skin (dune + the original top) to sand so nothing stony shows through.
        int floor = Math.max(minY, top - SURFACE_SKIN_DEPTH + 1);
        for (int y = duneTop; y >= floor; y--) {
            if (isTrackBlock(worldZ, y, bedY, railY, zMin, zMax, tg)) continue;
            if (!w.isSolidGround(dx, y, dz)) continue;               // only recolour solid ground, never air/water
            BlockState block = BeachPalette.surfaceBlock(duneTop - y, Disintegration.coherentNoise(seed, worldX, y, worldZ));
            if (!w.isSame(dx, y, dz, block)) { w.set(dx, y, dz, block); changed = true; }
        }
        return changed;
    }

    /**
     * Leading <b>shore</b> column where the band emerges from an ocean biome: a gentle sand ramp that
     * climbs smoothly from the natural ocean floor at the seaward edge ({@code progress 0}, submerged)
     * up to the waterline at the inland edge ({@code progress 1}, base {@code seaLevel-1}) — a natural
     * beach. The feathered noise mountains grow inland from that same {@code seaLevel-1} gate column, and
     * both add the same upward {@link #shoreDuneHeight} dunes with identical rounding, so the shore meets
     * BOTH the seabed and the mountains with no step/notch. Below the sand
     * surface is solid {@link BeachPalette} (sand → sandstone → stone, extended down to the seabed);
     * where the surface sits below sea level, shallows water fills from the sand up to sea level — so
     * the column reads submerged sand → waterline → dry sand → mountains. Seabed poking above the ramp
     * is cleared to water/air so the ramp is the true surface.
     *
     * <p>{@code progress} is {@link WorldGenCycle#netherBeachProgress} (0 seaward → 1 inland). Raw,
     * Sable-safe section writes via {@link ColumnWriter}; the track + (low-mound) corridor lane stay
     * clear so the train still rides through — by default the whole shore sits well below the bed.</p>
     */
    private boolean fillShoreColumn(ChunkAccess chunk, int dx, int dz, int worldX, int worldZ,
                                    int bedY, int railY, int zMin, int zMax, TunnelGeometry tg,
                                    int minY, int worldTop, int seaLevel, long seed, double progress) {
        int surfaceY = Math.max(minY, Math.min(worldTop, chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, dx, dz)));
        // Ramp from the natural ocean floor (progress 0 → submerged) up to the inland edge (progress 1),
        // where it hands off to the feathered mountains. The feather is 0 at the band gate, so the density
        // mountain's first solid block there lands at seaLevel-1 (the raise crosses 0 at seaLevel); the
        // ramp's base targets exactly that so the seam is flush.
        int mountainTop = seaLevel - 1;
        // Upward two-octave coherent dunes (broad swell + finer ripples) so the sub-sea ramp + waterline
        // read as a natural, wavy coastline rather than flat terraces along Z. The ramp and the dune are
        // rounded SEPARATELY — exactly like recolorShoreSkinColumn does (integer base + round(dune)) — so
        // at the inland edge both reduce to (seaLevel-1) + round(dune), identical to the feathered mountain's
        // gate column, and the seam is flush (combined rounding drifted ±1 when the dune fraction crossed .5).
        int rampTop = (int) Math.round(surfaceY + (mountainTop - surfaceY) * progress);
        int columnTop = rampTop + (int) Math.round(shoreDuneHeight(seed, worldX, worldZ));
        columnTop = Math.max(minY + 1, Math.min(worldTop, columnTop));
        // A shore is low, so it never qualifies as a tunnel — its corridor lane stays open for the train.
        boolean lanesTunnel = columnTop >= bedY + TUNNEL_CLEAR_HEIGHT;

        ColumnWriter w = new ColumnWriter(chunk);
        boolean changed = false;

        // Above the sand surface: shallows water up to sea level, air above it — clearing any natural
        // seabed that pokes above the ramp so the shore reads cleanly.
        int top = Math.min(worldTop, Math.max(seaLevel, surfaceY));
        for (int y = top; y > columnTop; y--) {
            if (isTrackBlock(worldZ, y, bedY, railY, zMin, zMax, tg)) continue;
            if (!lanesTunnel && y > bedY && inCorridorLane(worldZ, tg)) {
                if (!w.isAir(dx, y, dz)) { w.set(dx, y, dz, AIR); changed = true; } // keep the train lane clear
                continue;
            }
            // Vanilla ocean water tops out at seaLevel-1 (y=seaLevel is the first air); match it so the
            // shallows sit flush with the surrounding sea rather than one block proud.
            BlockState want = y < seaLevel ? WATER : AIR;
            if (!w.isSame(dx, y, dz, want)) { w.set(dx, y, dz, want); changed = true; }
        }

        // Solid sand body below the surface: sand → sandstone → stone with depth, extended down to the seabed.
        int floor = Math.max(minY, Math.min(columnTop - SHORE_BODY_DEPTH, surfaceY));
        for (int y = columnTop; y >= floor; y--) {
            if (isTrackBlock(worldZ, y, bedY, railY, zMin, zMax, tg)) continue;
            if (!lanesTunnel && y > bedY && inCorridorLane(worldZ, tg)) continue;
            BlockState block = BeachPalette.surfaceBlock(columnTop - y, Disintegration.coherentNoise(seed, worldX, y, worldZ));
            if (!w.isSame(dx, y, dz, block)) { w.set(dx, y, dz, block); changed = true; }
        }
        return changed;
    }

    /** Horizontal neighbour offsets {dx, dz} — the four sides a crossfade cell can face the core from. */
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    /**
     * The one-block face of the mountain that looks into the real-Nether core. The core carves its caverns
     * right up to the crossfade, leaving a cliff of overworld rock; repaint the rock (and water) cells that sit beside
     * a core cell (open or solid), so from inside the Nether the wall reads netherrack while the mountain
     * behind it — and its tunnel — stay stone. Whether a neighbouring core cell is open comes from
     * the same {@link NetherCoreGeometry} density {@link NetherCoreStamp} stamps with, so it is exact even
     * across a chunk border (no neighbour-chunk reads).
     *
     * <p>One block behind that face — a rock cell whose neighbour toward the core is a non-core band column
     * and whose next neighbour is an open core cell — becomes <b>obsidian</b>, so the wall into the Nether
     * reads stone → exactly one obsidian → netherrack. The face wins where a cell qualifies for both.</p>
     */
    private boolean coverCoreFacingFace(ChunkAccess chunk, int dx, int dz, int worldX, int worldZ, long seed,
                                        WorldGenCycle cycle, NetherCoreGeometry coreGeom, boolean endBandActive) {
        List<NetherCoreGeometry.Column> coreSides = new ArrayList<>(SIDES.length);
        List<NetherCoreGeometry.Column> behindSides = new ArrayList<>(SIDES.length);
        for (int[] side : SIDES) {
            int nx = worldX + side[0];
            int nz = worldZ + side[1];
            int nwx = NetherMountainTerrain.wavyX(seed, nx, nz);
            if (endBandActive && cycle.endMiddleRamp(nwx) > 0.0) continue;
            if (cycle.isNetherCore(nwx)) {
                coreSides.add(coreGeom.column(NetherCoreGeometry.sampleX(nwx), nz));
                continue;
            }
            // Two steps out: the neighbour is the (netherrack) face, its neighbour the open core.
            int nx2 = worldX + 2 * side[0];
            int nz2 = worldZ + 2 * side[1];
            int nwx2 = NetherMountainTerrain.wavyX(seed, nx2, nz2);
            if (!cycle.isNetherCore(nwx2)) continue;
            if (endBandActive && cycle.endMiddleRamp(nwx2) > 0.0) continue;
            behindSides.add(coreGeom.column(NetherCoreGeometry.sampleX(nwx2), nz2));
        }
        if (coreSides.isEmpty() && behindSides.isEmpty()) return false;
        ColumnWriter w = new ColumnWriter(chunk);
        boolean changed = false;
        for (int y = coreGeom.minCoreY(); y <= coreGeom.maxCoreY(); y++) {
            if (!NetherRockCover.isCoverable(w.state(dx, y, dz))) continue;
            if (facesCore(coreSides, y)) {
                w.set(dx, y, dz, NETHERRACK);
                changed = true;
            } else if (facesCore(behindSides, y)) {
                w.set(dx, y, dz, OBSIDIAN);
                changed = true;
            }
        }
        return changed;
    }

    /**
     * {@link #coverCoreFacingFace} for a Deeper Dark core: overworld rock facing the copied Otherside slab becomes
     * <b>sculk stone</b>, and the rock one block behind it <b>deepslate</b>, so the wall into the Deeper Dark reads
     * stone → deepslate → sculk stone, as the Nether's reads stone → obsidian → netherrack. Every slab row is core
     * terrain (bedrock floor to bedrock roof), so a neighbouring Otherside core column is enough — no neighbour
     * reads, the same seed-pure test the Nether face uses.
     */
    private boolean coverOthersideFacingFace(ChunkAccess chunk, int dx, int dz, int worldX, int worldZ, long seed,
                                             WorldGenCycle cycle, boolean endBandActive, NetherBandContext bandCtx,
                                             int bedY, int minY, int worldTop) {
        boolean face = false;
        boolean behind = false;
        for (int[] side : SIDES) {
            int nx = worldX + side[0];
            int nz = worldZ + side[1];
            int nwx = NetherMountainTerrain.wavyX(seed, nx, nz);
            if (endBandActive && cycle.endMiddleRamp(nwx) > 0.0) continue;
            if (cycle.isNetherCore(nwx)) {
                face |= NetherCoreStamp.isOthersideColumn(bandCtx, nx, nz);
                continue;
            }
            int nx2 = worldX + 2 * side[0];
            int nz2 = worldZ + 2 * side[1];
            int nwx2 = NetherMountainTerrain.wavyX(seed, nx2, nz2);
            if (!cycle.isNetherCore(nwx2)) continue;
            if (endBandActive && cycle.endMiddleRamp(nwx2) > 0.0) continue;
            behind |= NetherCoreStamp.isOthersideColumn(bandCtx, nx2, nz2);
        }
        if (!face && !behind) return false;
        ColumnWriter w = new ColumnWriter(chunk);
        boolean changed = false;
        int lo = Math.max(minY, OthersideCore.slabBottom(bedY));
        int hi = Math.min(worldTop, OthersideCore.slabTop(bedY));
        BlockState sculkStone = OthersideCore.sculkStone();
        for (int y = lo; y <= hi; y++) {
            BlockState cur = w.state(dx, y, dz);
            if (!NetherRockCover.isCoverable(cur)) continue;
            BlockState target = face ? sculkStone : DEEPSLATE;
            if (cur.is(target.getBlock())) continue;
            w.set(dx, y, dz, target);
            changed = true;
        }
        return changed;
    }

    /**
     * True when any of the neighbouring core columns has core terrain at {@code y} — open (air/lava) or
     * solid netherrack alike — so the layered wall is laid along the whole seam, not only its open faces.
     */
    private static boolean facesCore(List<NetherCoreGeometry.Column> coreSides, int y) {
        for (NetherCoreGeometry.Column c : coreSides) {
            if (!Double.isNaN(c.densityAt(y))) return true;
        }
        return false;
    }

    /** True for a block of a staircase or ladder standing beside the track, its platform included. */
    private static boolean isWayUp(List<StairsLocationData.Box> waysUp, int x, int y, int z) {
        for (StairsLocationData.Box box : waysUp) {
            if (box.covers(x, y, z)) return true;
        }
        return false;
    }

    /** True for the stone-brick bed and the two rail blocks — never overwritten so the train keeps its track. */
    private static boolean isTrackBlock(int worldZ, int y, int bedY, int railY, int zMin, int zMax, TunnelGeometry tg) {
        if (y == bedY && worldZ >= zMin && worldZ <= zMax) return true;
        return y == railY && (worldZ == tg.railZMin() || worldZ == tg.railZMax());
    }

    /** The train's Z corridor (tunnel wall span + margin) that track_bed will carve. */
    private static boolean inCorridorLane(int worldZ, TunnelGeometry tg) {
        return worldZ >= tg.wallMinZ() - CORRIDOR_MARGIN && worldZ <= tg.wallMaxZ() + CORRIDOR_MARGIN;
    }

    /**
     * Whether the band emerges from an <b>ocean biome</b> — sampled from the overworld biome source at the
     * band entrance (the seaward edge of the beach). Only ocean entrances get the leading sand shore; over
     * any other biome the beach stage is skipped. Rivers/lakes are excluded ({@code #minecraft:is_ocean}).
     */
    private static boolean isOceanEntrance(ServerLevel overworld, long entranceX, int trackZ, int seaLevel) {
        if (entranceX == Long.MIN_VALUE) return false;
        try {
            ChunkGenerator gen = overworld.getChunkSource().getGenerator();
            RandomState rs = overworld.getChunkSource().randomState();
            Holder<Biome> biome = gen.getBiomeSource().getNoiseBiome(
                    QuartPos.fromBlock((int) entranceX), QuartPos.fromBlock(seaLevel), QuartPos.fromBlock(trackZ),
                    rs.sampler());
            return biome.is(BiomeTags.IS_OCEAN);
        } catch (Throwable t) {
            return false; // never block worldgen on the biome probe
        }
    }

    /**
     * Surface foliage that the mountain may bury — leaves, logs, vines, saplings, flowers. Delegates to the
     * per-block cached predicate in {@link StrippableFoliage#isStrippable}; kept here for existing callers.
     */
    public static boolean isStrippableFoliage(BlockState state) {
        return StrippableFoliage.isStrippable(state);
    }
}

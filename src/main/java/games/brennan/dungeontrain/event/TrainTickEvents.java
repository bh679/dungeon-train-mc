package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.train.AppenderPhases;

import games.brennan.dungeontrain.ship.sable.DeadRiderAnchors;
import games.brennan.dungeontrain.ship.sable.DeadRiderServerCarry;
import games.brennan.dungeontrain.util.AsyncPerfLog;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.editor.VariantOverlayRenderer;
import games.brennan.dungeontrain.perf.CpuLoadSampler;
import games.brennan.dungeontrain.perf.EntityTickSplit;
import games.brennan.dungeontrain.perf.ServerLoadSampler;
import games.brennan.dungeontrain.perf.SpawnCounters;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.entity.MobCategory;
import games.brennan.dungeontrain.spawn.AmbientDensity;
import games.brennan.dungeontrain.perf.TickPhaseClock;
import games.brennan.dungeontrain.perf.TickPhaseClock.Phase;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import games.brennan.dungeontrain.worldgen.GenProfiler;
import games.brennan.dungeontrain.ship.CarriageDeck;
import games.brennan.dungeontrain.ship.ManagedShip;
import games.brennan.dungeontrain.ship.sable.PhysicsFreezeController;
import games.brennan.dungeontrain.ship.sable.PhysicsStepTimer;
import games.brennan.dungeontrain.ship.sable.PhysicsSubstepTuner;
import games.brennan.dungeontrain.ship.sable.SableManagedShip;
import games.brennan.dungeontrain.track.TrackGenerator;
import games.brennan.dungeontrain.track.TrackGeometry;
import games.brennan.dungeontrain.train.CarriageContentsPlacer;
import games.brennan.dungeontrain.train.CarriageFootprint;
import games.brennan.dungeontrain.train.ContentsDespawnController;
import games.brennan.dungeontrain.train.PlayerBlockBreakOff;
import games.brennan.dungeontrain.train.PlayerPlacedTrainBlocks;
import games.brennan.dungeontrain.train.RunwayZone;
import games.brennan.dungeontrain.train.ThrownOrShot;
import games.brennan.dungeontrain.train.TrainCarriageAppender;
import games.brennan.dungeontrain.train.TrainStaticContentsCarrier;
import games.brennan.dungeontrain.train.Trains;
import games.brennan.dungeontrain.train.WedgedMobEjector;
import games.brennan.dungeontrain.util.DtLogging;
import games.brennan.dungeontrain.util.ThrottledLog;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.joml.Vector3dc;
import org.joml.primitives.AABBdc;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Per-tick server logic for trains. The train architecture is now N
 * single-carriage Sable sub-levels grouped by {@code trainId}; this class
 * dispatches per-train work (kill-ahead runway clearance, track-fill,
 * tunnel-fill) onto a designated lead or tail carriage rather than running
 * heavy operations once per carriage.
 *
 * <p>Block clearance is primarily pre-emptive: the corridor envelope is carved at world-gen time
 * ({@code TrackGenerator.placeTracksForChunk}) and re-swept when a chunk loads
 * ({@code CorridorCleanupEvents}), so in the normal case the train rides into air it never had to
 * carve. {@link #sweepFootprint} is the runtime backstop for what those two cannot cover — blocks
 * that appear after a chunk was swept (player-built, grown, or outside the swept corridor) — and it
 * breaks them properly, with drops, particles and sound, rather than phasing through them.</p>
 *
 * <p>Entities INSIDE the train's current AABB (e.g. dropped items in carriage
 * interiors, like vase loot) are spared — only the runway in front of the
 * lead carriage is wiped.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class TrainTickEvents {

    private static final Logger JITTER_LOGGER = LoggerFactory.getLogger(DtLogging.JITTER);
    /**
     * Windowed summaries lag reports are read from ({@code [mspt]}, {@code [gen.timing]},
     * {@code [sweep.perf]}, {@code [ud-drain.win]}, throttled {@code [stuck.timing]}): one line per
     * window, left at DEBUG in players' debug.log while the jitter namespace is capped at INFO.
     */
    private static final Logger PERF_LOGGER = LoggerFactory.getLogger(DtLogging.PERF);
    /** {@code [stuck.timing]} fires on every slow tick — every tick, on a lagging machine. One per window. */
    private static final ThrottledLog STUCK_TIMING_LOG = new ThrottledLog(2_000);
    private static final Logger LOGGER = LoggerFactory.getLogger(TrainTickEvents.class);
    /** Per-tick budget threshold above which a sub-task breakdown logs at DEBUG. */
    private static final long STUCK_TIMING_THRESHOLD_MS = 5;
    /** An appender tick this slow also writes its phase split ({@code [stuck.appender]}), unthrottled. */
    private static final long STUCK_APPENDER_THRESHOLD_MS = 50;
    /**
     * Its own throttle, apart from {@link #STUCK_TIMING_LOG}'s, so a slow tick of another subsystem can never
     * swallow an appender line; one line a second at most, slowTicks= counting the rest, for a machine so
     * loaded that every appender tick crosses the threshold.
     */
    private static final ThrottledLog STUCK_APPENDER_LOG = new ThrottledLog(1_000);

    /**
     * Diagnostic radius (blocks) for the {@code near=} field in the
     * {@code [stuck.timing]} line. A carriage is counted "near" if its
     * {@link ManagedShip#worldAABB()} is within this distance of any player —
     * a proxy for the set that genuinely needs a live physics body (the player
     * rides/collides only with nearby carriages). Contrast with
     * {@code carriages=} (every resident carriage, all of which are physics-
     * active in Sable's shared Rapier scene today): {@code carriages − near} is
     * the over-held, needlessly physics-ticked set this profiling exists to
     * size. Not a gameplay knob — it does not change what stays resident.
     */
    private static final double PHYSICS_NEAR_RADIUS = 48.0;
    private static final double PHYSICS_NEAR_RADIUS_SQ = PHYSICS_NEAR_RADIUS * PHYSICS_NEAR_RADIUS;

    /** Period (ticks) for the steady-state {@code [mspt]} sample line. 40t = 2s. */
    private static final int MSPT_LOG_PERIOD_TICKS = 40;
    /** A window this slow on average also writes its full phase split ({@code [mspt.phases]}). */
    private static final double PHASES_LOG_TICK_MS = 40.0;
    /** So does a window holding one tick this long. */
    private static final double PHASES_LOG_TICK_MAX_MS = 100.0;
    /** Entity types named in {@code [mspt.phases] top=}. */
    private static final int PHASES_TOP_TYPES = 3;

    /** Below this total drain time (it prints as 0.00 ms) an applied==0 {@code [ud-drain.win]} window is skipped. */
    private static final long UD_DRAIN_WIN_IDLE_NANOS = 5_000L;

    /**
     * Distance ahead of the lead carriage along velocity that
     * {@link #killEntitiesAhead} sweeps each tick. 8 blocks at 2 m/s ≈ 0.1
     * block/tick gives ~80 ticks (4 s) of advance notice to evict mobs.
     */
    private static final int LOOKAHEAD_BLOCKS = 8;

    /**
     * Max world blocks {@link #sweepFootprint} may destroy per level tick, summed across ALL trains in
     * the level (not per carriage — a 30-carriage train would otherwise multiply the worst case by 30).
     *
     * <p>Steady-state hits are ~0: worldgen and {@code CorridorCleanupEvents} pre-clear the collision
     * envelope, so the sweep finds nothing but air. The cap only bites when a train enters an un-swept
     * region, a player walls the corridor, or a gravity-block column keeps collapsing into the envelope.
     * Cells left unbroken are simply retried next tick, so a wall erodes over a few ticks instead of
     * spiking one.</p>
     */
    private static final int MAX_BLOCK_BREAKS_PER_TICK = 256;

    /**
     * Blocks by which {@link #killEntitiesAhead} inflates the spared train AABB for {@link ItemEntity}
     * only, so drops produced by {@link #sweepFootprint} at the train's leading face aren't discarded
     * as runway clutter before they fall behind the train.
     */
    private static final double ITEM_SPARE_INFLATE = 1.5;

    /**
     * Entity-type namespaces whose entities ride the train and must survive
     * the kill-ahead runway sweep. PlayerMobs ({@code playermob:*}) fall off
     * carriages by design and run recovery AI to bridge back on (PlayerMob
     * issue #35, behavior #2); discarding them on contact deletes them before
     * recovery can run. String-keyed so DT needs no compile/runtime dependency
     * on the PlayerMob mod — if PlayerMob isn't installed, no
     * {@code playermob:*} entity types exist and {@link #isTrainPassenger} is
     * simply never true.
     */
    private static final Set<String> TRAIN_PASSENGER_NAMESPACES = Set.of("playermob");

    /** Phase + period for the periodic track-fill drain. */
    private static final int TRACK_FILL_PERIOD_TICKS = 10;
    private static final int TRACK_FILL_PHASE_OFFSET = 5;

    /**
     * Per-tick nanoTime budget for the deferred upside-down-mirror drain (the streaming scenery, not the
     * train's own path — that goes through the un-budgeted backstop). Bounds the added main-thread cost so
     * a generation burst is spread across ticks instead of spiking the gen tick (~7 ms/chunk).
     */
    private static final long MIRROR_DRAIN_BUDGET_NANOS = 3_000_000L; // 3 ms
    /**
     * Blocks ahead of the train (along velocity) the mirror BACKSTOP force-applies, bypassing the budget,
     * so the flipped corridor is never missing under a carriage. Covers the appender's ~48-block forward
     * spawn reach so a just-spawned front carriage lands on already-mirrored terrain.
     */
    private static final int MIRROR_BACKSTOP_AHEAD_BLOCKS = 48;
    /**
     * Period (ticks) of the mirror-drain reconcile safety scan: when the READY set has drained empty but
     * pending chunks remain, re-scan pending once for any now-appliable chunk that the {@code ChunkEvent.Load}
     * promotion may have missed. Rare + only-when-idle, so it costs ~1% of the old every-tick full scan.
     */
    private static final int MIRROR_RECONCILE_PERIOD_TICKS = 100;

    /**
     * Debug A/B switch (default {@code false} = the ready-set drain). When {@code true}, the drain reverts
     * to the pre-fix behaviour — sort + scan the ENTIRE pending set every tick, leaving neighbour-incomplete
     * frontier chunks in the queue to be re-checked forever. Flip live with
     * {@code /dungeontrain debug mirror-drain legacy|ready|status} to compare {@code [ud-drain] ms=} in the
     * same world/spot (like {@code physicsfreeze}). Not persisted; testing aid only.
     */
    public static volatile boolean mirrorDrainLegacy = false;

    private static int tickCounter = 0;

    /** Min ticks between two {@link #logBreaks} lines, so ploughing a wall can't flood the log. 20t = 1s. */
    private static final int BREAK_LOG_THROTTLE_TICKS = 20;

    /** Sentinel for "this line has never been emitted" — see {@link #throttled}. */
    private static final long NEVER_LOGGED = Long.MIN_VALUE;

    /** Game time of the last emitted break line; see {@link #logBreaks}. */
    private static long lastBreakLogTick = NEVER_LOGGED;

    // ---- [sweep.perf] accumulators --------------------------------------------------------------
    // Server-thread only, so plain fields are safe. Reset each report window by logSweepPerf.
    // Kept (at DEBUG) rather than deleted with the rest of the scaffolding: this is what measured the
    // feature's cost as unattributable above noise, and it is the standing instrument for re-checking
    // that if the sweep ever changes. perfLookups counts CarriageDeck.blockAt calls — the only
    // genuinely costly operation block-breaking added.
    private static long perfNanos;
    private static long perfMaxNanos;
    private static long perfCells;
    private static long perfNonAir;
    private static long perfLookups;
    private static long perfBreaks;
    /** Footprint columns skipped because their chunk was not yet FULL-loaded (see ChunkColumnCache). */
    private static long perfUnloadedCols;
    /** Break/drain writes deferred because a neighbour across a chunk edge was not loaded. */
    private static long perfDeferredWrites;
    private static int perfTicks;
    /** Resident carriages offered to the sweep, and how many of those were read whole (see SweepWindow). */
    private static long perfCarriages;
    private static long perfFullSweeps;

    /** A carriage's box at its last sweep, and when, so entries for unloaded carriages can be dropped. */
    private record SweptBox(SweepWindow.Box box, long gameTime) {}

    /**
     * Where each carriage's box was the last time {@link #sweepFootprint} read it, by sub-level id.
     * Server-thread only. A carriage that was not swept last tick (culled, held, unloaded) is simply
     * further from its remembered box, which {@link SweepWindow#pick} answers with a whole read.
     */
    private static final Map<UUID, SweptBox> lastSwept = new java.util.HashMap<>();
    private static final long SWEPT_BOX_KEEP_TICKS = 200L;

    private TrainTickEvents() {}

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer sp) {
            VariantOverlayRenderer.forget(sp);
            games.brennan.dungeontrain.editor.MenuControllers.onLogout(sp);
        }
    }

    /**
     * Count each newly-<em>generated</em> overworld chunk reaching FULL, for the {@code [gen.timing]}
     * per-chunk normalisation (see {@link GenProfiler}). {@code isNewChunk()} distinguishes fresh
     * generation from a region-file reload; overworld-only matches the band/train dimension. Fires on
     * the main server thread, so a plain counter increment is safe. No-op unless the profiler is enabled.
     */
    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!GenProfiler.enabled()) return;
        if (!(event.getLevel() instanceof ServerLevel lvl)) return;
        if (!lvl.dimension().equals(Level.OVERWORLD)) return;
        if (!event.isNewChunk()) return;
        GenProfiler.countChunk();
    }

    /**
     * Drain and log the {@code [gen.timing]} gen-attribution window (see {@link GenProfiler}). Fires
     * from the overworld level tick every {@link #MSPT_LOG_PERIOD_TICKS} ticks, gated on
     * {@code chunksFulled>0} so idle / stationary windows (no new chunks generated → nothing to
     * attribute) stay quiet. The window ms are a <b>parallel sum across worldgen worker threads</b>, so
     * they can exceed the wall-clock window and must not be compared to {@code avgTickMs} — the
     * load-bearing figures are the {@code perChunk} ones. {@code core}, {@code deco} and {@code otherside} are sub-portions of {@code nether}.
     */
    private static void logGenTiming(ServerLevel level) {
        GenProfiler.Sample s = GenProfiler.sampleAndReset();
        double endSampleMs = s.ms(GenProfiler.Bucket.END_BAND_SAMPLE);
        double endApplyMs = s.ms(GenProfiler.Bucket.END_BAND_APPLY);
        // End-band sampling runs off the gen workers, so a window can have End work and no chunks fulled.
        if (s.chunks() <= 0 && endSampleMs <= 0 && endApplyMs <= 0) return;
        AsyncPerfLog.debug(PERF_LOGGER, 
            "[gen.timing] dim={} chunksFulled={} dtGenMs={} perChunkDtMs={} | totals df={} nether={} core={} deco={} otherside={} biome={} pick={} mirror={} netherStrip={} track={} disint={} erosion={} chuncks={} spheres={} stacks={} legacy={} sphSample={} sphApply={} endSample={} endApply={} | perChunk df={} nether={} core={} deco={} otherside={} biome={} pick={} mirror={} netherStrip={} track={} disint={} erosion={} chuncks={} spheres={} stacks={} legacy={}",
            level.dimension().location(), s.chunks(),
            String.format("%.2f", s.dtTotalMs()), String.format("%.3f", s.dtTotalPerChunkMs()),
            String.format("%.2f", s.ms(GenProfiler.Bucket.DF)),
            String.format("%.2f", s.ms(GenProfiler.Bucket.NETHER_FEATURE)),
            String.format("%.2f", s.ms(GenProfiler.Bucket.CORE_REPLACE)),
            String.format("%.2f", s.ms(GenProfiler.Bucket.NETHER_DECO)),
            String.format("%.2f", s.ms(GenProfiler.Bucket.OTHERSIDE_CORE)),
            String.format("%.2f", s.ms(GenProfiler.Bucket.BIOME_FORCE)),
            String.format("%.2f", s.ms(GenProfiler.Bucket.BIOME_PICK)),
            String.format("%.2f", s.ms(GenProfiler.Bucket.MIRROR_PRECOMPUTE)),
            String.format("%.2f", s.ms(GenProfiler.Bucket.NETHER_STRIP_PRECOMPUTE)),
            String.format("%.2f", s.ms(GenProfiler.Bucket.TRACK_FEATURE)),
            String.format("%.2f", s.ms(GenProfiler.Bucket.DISINTEGRATION)),
            String.format("%.2f", s.ms(GenProfiler.Bucket.EROSION)),
            String.format("%.2f", s.ms(GenProfiler.Bucket.CHUNCKS_SLICE)),
            String.format("%.2f", s.ms(GenProfiler.Bucket.SPHERES_CARVE)),
            String.format("%.2f", s.ms(GenProfiler.Bucket.STACKS_FEATURE)),
            String.format("%.2f", s.ms(GenProfiler.Bucket.LEGACY)),
            String.format("%.2f", s.ms(GenProfiler.Bucket.SPHERES_FOREIGN_SAMPLE)),
            String.format("%.2f", s.ms(GenProfiler.Bucket.SPHERES_FOREIGN_APPLY)),
            String.format("%.2f", endSampleMs),
            String.format("%.2f", endApplyMs),
            String.format("%.3f", s.perChunkMs(GenProfiler.Bucket.DF)),
            String.format("%.3f", s.perChunkMs(GenProfiler.Bucket.NETHER_FEATURE)),
            String.format("%.3f", s.perChunkMs(GenProfiler.Bucket.CORE_REPLACE)),
            String.format("%.3f", s.perChunkMs(GenProfiler.Bucket.NETHER_DECO)),
            String.format("%.3f", s.perChunkMs(GenProfiler.Bucket.OTHERSIDE_CORE)),
            String.format("%.3f", s.perChunkMs(GenProfiler.Bucket.BIOME_FORCE)),
            String.format("%.3f", s.perChunkMs(GenProfiler.Bucket.BIOME_PICK)),
            String.format("%.3f", s.perChunkMs(GenProfiler.Bucket.MIRROR_PRECOMPUTE)),
            String.format("%.3f", s.perChunkMs(GenProfiler.Bucket.NETHER_STRIP_PRECOMPUTE)),
            String.format("%.3f", s.perChunkMs(GenProfiler.Bucket.TRACK_FEATURE)),
            String.format("%.3f", s.perChunkMs(GenProfiler.Bucket.DISINTEGRATION)),
            String.format("%.3f", s.perChunkMs(GenProfiler.Bucket.EROSION)),
            String.format("%.3f", s.perChunkMs(GenProfiler.Bucket.CHUNCKS_SLICE)),
            String.format("%.3f", s.perChunkMs(GenProfiler.Bucket.SPHERES_CARVE)),
            String.format("%.3f", s.perChunkMs(GenProfiler.Bucket.STACKS_FEATURE)),
            String.format("%.3f", s.perChunkMs(GenProfiler.Bucket.LEGACY)));
    }

    /** One decimal, for the per-tick phase fields. */
    private static String ms1(double ms) {
        return String.format(java.util.Locale.ROOT, "%.1f", ms);
    }

    /**
     * The full phase split of a slow window, on its own line so ordinary windows stay short. Every
     * value is mean ms per tick; they add up to {@code tickMs} with {@code otherDims} and {@code rest}.
     * {@code entPlayers}/{@code entCarriage}/{@code entWorld} break {@code ent} down and are not
     * added again; {@code top} is the costliest entity types. The {@code ct*} fields after it break
     * {@code chunkTick} down, and the {@code sp*} ones count what natural spawning did over the whole
     * window (totals, not per tick). See scripts/perf/README.md.
     */
    private static void logPhases(ServerLevel level, TickPhaseClock.Window w, double tickMs,
                                  double otherDimsMs, double restMs, String topTypes, long[] spawns,
                                  List<TickPhaseClock.OtherLevel> otherLevels) {
        StringBuilder sb = new StringBuilder(640);
        sb.append("[mspt.phases] dim=").append(level.dimension().location())
            .append(" tickMs=").append(ms1(tickMs));
        for (Phase p : Phase.values()) {
            sb.append(' ').append(p.label()).append('=').append(ms1(w.ms(p)));
            if (p == Phase.ENTITIES) {
                sb.append(" entPlayers=").append(ms1(w.entityMs(TickPhaseClock.EntityGroup.PLAYERS)))
                    .append(" entCarriage=").append(ms1(w.entityMs(TickPhaseClock.EntityGroup.CARRIAGE)))
                    .append(" entWorld=").append(ms1(w.entityMs(TickPhaseClock.EntityGroup.WORLD)));
            }
        }
        sb.append(" otherDims=").append(ms1(otherDimsMs)).append(" rest=").append(ms1(restMs))
            .append(" top=").append(topTypes.isEmpty() ? "none" : topTypes);
        for (TickPhaseClock.ChunkPart part : TickPhaseClock.ChunkPart.values()) {
            sb.append(' ').append(part.label()).append('=').append(ms1(w.chunkPartMs(part)));
        }
        for (SpawnCounters.Step step : SpawnCounters.Step.values()) {
            sb.append(' ').append(step.label()).append('=').append(spawns[step.ordinal()]);
        }
        NaturalSpawner.SpawnState caps = level.getChunkSource().getLastSpawnState();
        sb.append(" spMonsters=").append(caps == null ? 0 : caps.getMobCategoryCounts().getInt(MobCategory.MONSTER))
            .append(" spChunks=").append(caps == null ? 0 : caps.getSpawnableChunkCount())
            .append(" spNear=").append(AmbientDensity.highestCount());
        sb.append(" dims=").append(otherDims(otherLevels, w.ticks()));
        AsyncPerfLog.debug(PERF_LOGGER, "{}", sb.toString());
    }

    /**
     * Every other level as {@code name:tickMs/physMs} (mean ms per tick: its whole tick, and the
     * Sable step inside it), comma separated, or {@code none}. Last on the phases line.
     */
    static String otherDims(List<TickPhaseClock.OtherLevel> otherLevels, long ticks) {
        StringBuilder sb = new StringBuilder();
        for (TickPhaseClock.OtherLevel o : otherLevels) {
            if (!(o.level() instanceof ServerLevel other)) continue;
            if (sb.length() > 0) sb.append(',');
            sb.append(other.dimension().location()).append(':')
                .append(ms1(ticks <= 0 ? 0.0 : o.totalNanos() / 1_000_000.0 / ticks)).append('/')
                .append(ms1(ticks <= 0 ? 0.0 : o.physNanos() / 1_000_000.0 / ticks));
        }
        return sb.length() == 0 ? "none" : sb.toString();
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        // [gen.timing] flush — drain the worker-thread gen-attribution buckets once per window from the
        // OVERWORLD level only (the buckets are global; flushing per-level would double-reset them). Placed
        // before the no-trains early return below so it still flushes if the train is momentarily culled.
        if (GenProfiler.enabled()
            && level.dimension().equals(Level.OVERWORLD)
            && level.getGameTime() % MSPT_LOG_PERIOD_TICKS == 0) {
            logGenTiming(level);
        }

        // A dead rider's server body rides on with its carriage, so the appender's keep-alive, the
        // entity trackers and the chunk view below all measure from where the client shows them.
        DeadRiderServerCarry.tick(level);

        // Carriage plots get their POI data read ahead, so a stamp or a villager search never waits on disk.
        games.brennan.dungeontrain.ship.sable.PlotPoiWarmup.onLevelTick(level);

        long t0 = System.nanoTime();
        long c0 = AppenderPhases.cpuNow();

        // Append-only carriage spawner — adds carriages ahead of (or behind)
        // the player as they move, never erases. Each new carriage is its
        // own Sable sub-level. See plans/wild-leaping-taco.md (Gate B.1).
        TrainCarriageAppender.onLevelTick(level);
        long tAfterAppender = System.nanoTime();
        long cAfterAppender = AppenderPhases.cpuNow();

        VariantOverlayRenderer.onLevelTick(level);
        long tAfterOverlay = System.nanoTime();

        Map<UUID, List<Trains.Carriage>> trainsById = Trains.byTrainId(level);
        // Where the carriages are, for next tick's entity-time split (entCarriage= vs entWorld=).
        EntityTickSplit.setCarriageBoxes(level, ServerLoadSampler.carriageBoxes(trainsById), level.getGameTime());
        long tAfterFindTrains = System.nanoTime();
        if (trainsById.isEmpty()) {
            // No trains here — if we had lowered this level's physics substeps for a
            // long train that has since despawned, restore its baseline (#642).
            PhysicsSubstepTuner.restoreIfTuned(level);
            // Still drain any deferred upside-down mirrors: a player can explore the band on foot with the
            // train culled elsewhere, and the marker/queue outlive the train. Backstop is a no-op with no
            // train; the budgeted drain orders by nearest player instead.
            drainPendingMirrors(level, trainsById);
            tickCounter++;
            return;
        }

        // Physics-freeze reconcile (#646 soft-freeze): park (freeze) every carriage no client is
        // tracking — leaving its body in the scene but skipping Sable's per-body work and DT's
        // teleport — so physics cost scales with watched carriages, not train length. Runs every tick
        // so it reacts promptly to players/mobs crossing the freeze boundary. Stacks with the substep
        // tuner above. See PhysicsFreezeController.
        // A player inside a dimensional carriage still tracks the carriages overhead but cannot see
        // them; PortalTrainFreeze worked out who those are on this level's portal pass.
        PhysicsFreezeController.reconcile(level, trainsById,
            player -> games.brennan.dungeontrain.portal.PortalTrainFreeze.isSecluded(level, player));

        // A ragdoll needs Sable's full substeps while it lands or it can end up inside the deck, and it
        // lands within the 2 s the tuner's own window takes, so this looks every tick.
        PhysicsSubstepTuner.tickLanding(level);

        // Distance gate for DESPAWNING carriage contents mobs — the mirror of the spawn gate in
        // TrainCarriageAppender. Sweeps the mobs of any carriage group no player has been near for a
        // few seconds into an on-disk snapshot and restores them when a player comes back, so AI cost
        // scales with watched carriages rather than train length. Runs AFTER the freeze reconcile on
        // purpose: a carriage coming back into range is unfrozen by that pass first, and a frozen
        // carriage's pose is stale, which would make the ship→world restore land in the wrong place.
        // See ContentsDespawnController.
        ContentsDespawnController.reconcile(level, trainsById, DeadRiderAnchors.withDead(level));

        // Re-anchor static carriage-contents entities (End Crystals, paintings, item frames) that
        // Sable's move-driven carry never binds, so they ride the train instead of being left at
        // their spawn coordinate. Runs after the freeze reconcile so a parked carriage's settled
        // pose is the one we read (a stationary carriage re-anchor is a harmless no-op). Walks its
        // own small registry — effectively free when no such decor exists. See
        // TrainStaticContentsCarrier.
        TrainStaticContentsCarrier.onLevelTick(level);

        // Steady-state MSPT sample every MSPT_LOG_PERIOD_TICKS. Unlike the
        // [stuck.timing] line below (which measures only THIS handler's train work
        // and only fires on >5ms ticks), this pairs the server's mean tick time —
        // which INCLUDES the Sable sub-level physics that runs in ServerLevel.tick,
        // the ~70% hotspot this handler never sees — with the resident (carriages)
        // vs near counts, and since the 2026-09 mining-delay fix with that hotspot
        // measured directly: physMs= is the mean per-tick wall time of the native
        // Rapier step over the window (RapierPipelineTimingMixin), substeps= the
        // live Sable setting the tuner controls, blockChanges= the carriage-block
        // edits (mining/placing) that hit the voxel collider in the window.
        // batchedBlockChanges= the per-block updates a carriage stamp deferred and
        // colliderRebuilds= the whole-section uploads that replaced them (ColliderBatch),
            // blockChangeMs= the wall time of Sable's per-block handling over the window.
        // stepDeferred= block changes a collision callback made inside Sable's native step,
        // deferred past it (ColliderBatch#callForced) — each one used to freeze the server. Lets
        // MSPT-vs-resident-carriage scaling and the substep A/B be read straight
        // from the log, no /spark or /tick query. getAverageTickTimeNanos() is
        // server-wide (dominated by the train dimension's physics). See
        // project_sable_physics_shared_scene_resident_scaling.
        if (level.getGameTime() % MSPT_LOG_PERIOD_TICKS == 0) {
            int carriages = 0;
            for (List<Trains.Carriage> t : trainsById.values()) carriages += t.size();

            // Drained unconditionally, so the window never spans more than one period. Before the
            // tuner, which reads this window's time; substeps= is likewise what the window ran with,
            // not what the tuner picks for the next one.
            PhysicsStepTimer.Window physics = PhysicsStepTimer.drain();
            double physMs = physics.avgStepMs(MSPT_LOG_PERIOD_TICKS);
            int windowSubsteps = PhysicsSubstepTuner.currentSubsteps(level);

            // Adaptive physics-substep tuning keys off the same resident sub-level
            // count sampled here (see PhysicsSubstepTuner / issue #642), and off physMs. Runs
            // every period regardless of log level — both are computed unconditionally.
            PhysicsSubstepTuner.reconcile(level, carriages, physMs);

            logSweepPerf(level);

            // The non-physics suspects for a slow window (GC, synchronous chunk loads, entity load,
            // the worst single tick) — appended after the physics fields so older parsers keep
            // reading. See ServerLoadSampler and scripts/perf/README.md.
            ServerLoadSampler.Window load = ServerLoadSampler.drain(level, trainsById, MSPT_LOG_PERIOD_TICKS);
            double avgTickMs = level.getServer().getAverageTickTimeNanos() / 1_000_000.0;
            // Where the window's tick time went (TickPhaseClock). tickMs is the mean of the same 40
            // ticks the phases cover, unlike avgTickMs (vanilla's 100-tick mean); restMs is what no
            // phase saw, near zero unless a probe is missing. Drained every window, like the rest.
            TickPhaseClock.Window phases = TickPhaseClock.drain(level);
            String topTypes = EntityTickSplit.drainTop(level, PHASES_TOP_TYPES, phases.ticks(),
                type -> type instanceof EntityType<?> t ? EntityType.getKey(t).getPath() : "?");
            long[] spawns = SpawnCounters.drain();
            double tickMs = load.tickMeanMs();
            double chunkMs = phases.levelMs(Phase.CHUNK_TICKETS) + phases.levelMs(Phase.CHUNK_TICK)
                + phases.levelMs(Phase.CHUNK_UNLOAD);
            double restMs = tickMs - phases.totalMs() - load.otherDimsMs();
            // Was the step waiting or working: the stepping thread's own CPU inside the native
            // step, the other levels' Sable part, and how busy the machine was (CpuLoadSampler).
            CpuLoadSampler.Window cpu = CpuLoadSampler.drain();
            List<TickPhaseClock.OtherLevel> otherLevels = TickPhaseClock.drainOthers(level);
            long otherPhysNanos = 0;
            for (TickPhaseClock.OtherLevel o : otherLevels) otherPhysNanos += o.physNanos();
            double otherDimsPhysMs = phases.ticks() <= 0 ? 0.0 : otherPhysNanos / 1_000_000.0 / phases.ticks();
            // secluded: carriages tracked only by players inside a dimensional carriage, which the
            // freeze counts as untracked (player log of 17 Oct 2026).
            // activeTracked/activeEntity/activeSettling, maxBodyLag and reanchors: why each
            // resident carriage is still being stepped, how far the parked ones sit behind
            // their poses, and how many carriages re-anchored in the window — the fields
            // needed to attribute a slow physMs while the player is away from the train
            // (player logs of 28 Sep 2026: 45–205 ms at near=0). See PhysicsFreezeController.
            AsyncPerfLog.debug(PERF_LOGGER, "[mspt] dim={} avgTickMs={} carriages={} near={} trains={} physMs={} substeps={} blockChanges={} activeTracked={} activeEntity={} activeSettling={} frozen={} maxBodyLag={} reparks={} reanchors={} colliderRebuilds={} batchedBlockChanges={} blockChangeMs={}"
                    + " gcMs={} gcN={} heapUsedMb={} heapMaxMb={} chunkWaitMs={} chunkWaits={} chunksLoaded={} pendingChunkTasks={} entities={} onCarriages={} tickMaxMs={}"
                    + " stepDeferred={} secluded={}"
                    + " tickMs={} entMs={} beMs={} chunkMs={} evMs={} otherDimsMs={} restMs={}"
                    + " physCpuMs={} physSteps={} physMaxMs={} otherDimsPhysMs={} procCores={} sysLoad={} cores={}",
                level.dimension().location(), String.format("%.2f", avgTickMs), carriages,
                countNearCarriages(level, trainsById), trainsById.size(),
                String.format("%.2f", physMs),
                windowSubsteps, physics.blockChanges(),
                PhysicsFreezeController.lastActiveTracked(), PhysicsFreezeController.lastActiveEntity(),
                PhysicsFreezeController.lastActiveSettling(), PhysicsFreezeController.lastFrozen(),
                String.format("%.1f", PhysicsFreezeController.lastMaxBodyLagBlocks()),
                PhysicsFreezeController.drainReparks(), physics.reanchors(),
                physics.colliderRebuilds(), physics.batchedBlockChanges(),
                String.format("%.2f", physics.blockChangeMs()),
                load.gcMillis(), load.gcCount(), load.heapUsedMb(), load.heapMaxMb(),
                String.format("%.2f", load.chunkWaitMs()), load.chunkWaits(),
                load.chunksLoaded(), load.pendingChunkTasks(), load.entities(), load.onCarriages(),
                String.format("%.2f", load.tickMaxMs()),
                physics.stepDeferredBlockChanges(), PhysicsFreezeController.lastSecluded(),
                ms1(tickMs), ms1(phases.levelMs(Phase.ENTITIES)), ms1(phases.levelMs(Phase.BLOCK_ENTITIES)),
                ms1(chunkMs), ms1(phases.levelMs(Phase.EV_PRE) + phases.levelMs(Phase.EV_POST)),
                ms1(load.otherDimsMs()), ms1(restMs),
                String.format(java.util.Locale.ROOT, "%.2f", physics.avgStepCpuMs(MSPT_LOG_PERIOD_TICKS)),
                physics.steps(), ms1(physics.stepMaxMs()), ms1(otherDimsPhysMs),
                String.format(java.util.Locale.ROOT, "%.2f", cpu.processCores()),
                String.format(java.util.Locale.ROOT, "%.2f", cpu.systemLoad()), cpu.cores());
            if (TickPhaseClock.LOG_EVERY_WINDOW || tickMs >= PHASES_LOG_TICK_MS || load.tickMaxMs() >= PHASES_LOG_TICK_MAX_MS) {
                logPhases(level, phases, tickMs, load.otherDimsMs(), restMs, topTypes, spawns, otherLevels);
            }
        }

        // Kill-ahead runs once per unbroken run of a train's groups, against that
        // run's lead carriage's runway. Other carriages of the run are inside its
        // AABB, which is what the kill-ahead filter spares.
        int killVictims = 0;
        for (List<Trains.Carriage> train : trainsById.values()) {
            // One runway per unbroken run of groups: players far apart on one train each have
            // their own stretch of it loaded, and each stretch has a leading face of its own.
            for (List<Trains.Carriage> run : CarriageFootprint.runs(train)) {
                killVictims += killEntitiesAhead(level, run);
            }
        }
        long tAfterKill = System.nanoTime();
        for (List<Trains.Carriage> train : trainsById.values()) {
            // Mobs stuck in a carriage floor (head through the deck) go out beside the carriage;
            // kill-ahead no longer catches them since walked-off mobs were spared.
            WedgedMobEjector.eject(level, train);
        }
        long tAfterWedged = System.nanoTime();

        // One pass over each carriage's footprint doing both block-breaking and fluid displacement.
        //
        // BREAK: the train is kinematic, so it phases through anything the pre-emptive corridor clears
        // (worldgen + CorridorCleanupEvents) missed — a player's wall, a grown tree, a structure
        // outside the swept corridor. Breaking here is what makes contact visible: particles, sound
        // and drops. Runs AFTER killEntitiesAhead so this tick's drops aren't seen by the kill sweep;
        // by the next tick the train has advanced and they sit safely behind it.
        //
        // FLUID: the FlowingFluidExternalWaterMixin veto blocks fluid from *flowing into* a carriage
        // AABB, but it cannot remove fluid already in a cell — and a moving train sweeps forward over
        // world cells that may hold water (a track corridor flooded from an adjacent ocean/river, or a
        // water crossing). Clearing those cells each tick keeps the train dry, like a hull pushing
        // water aside; the veto then holds the cell against re-inflow. Together: no fluid into/through
        // the train, water flows around it (see TrainFluidBarrier / plans/snazzy-churning-snowglobe.md).
        //
        // The break budget is shared across every train in the level, so one long train (or several)
        // can't multiply the worst-case cost.
        int blocksBroken = 0;
        for (List<Trains.Carriage> train : trainsById.values()) {
            blocksBroken += sweepFootprint(level, train, MAX_BLOCK_BREAKS_PER_TICK - blocksBroken);
        }
        // Player-added blocks also break off against other physics objects (non-train sub-levels),
        // which the terrain sweep cannot see. Same budget; ~free unless a player has built on the train.
        for (List<Trains.Carriage> train : trainsById.values()) {
            blocksBroken += PlayerBlockBreakOff.checkPhysicsContacts(level, train, MAX_BLOCK_BREAKS_PER_TICK - blocksBroken);
        }
        long tAfterFluid = System.nanoTime();
        recordSweepPerf(tAfterFluid - tAfterWedged, blocksBroken);
        pruneSweptBoxes(level.getGameTime());

        // ShipyardShifter intentionally NOT invoked on the per-carriage
        // architecture: it would shift each carriage's pivot independently
        // and cause inter-carriage drift. Sable has no 128-chunk shipyard
        // wall, so the shifter's purpose (the VS workaround) is moot.
        // TrainChainManager also stays disabled — chains were a VS-wall
        // workaround. See plans/wild-leaping-taco.md.

        // Track-fill drains the tail's pendingChunks queue. The tail
        // (lowest pIdx) rarely changes once the train is moving forward
        // — only when the appender extends the train backward — so the
        // queue stays put across most of the train's lifetime.
        if (DungeonTrainConfig.getGenerateTracks()
            && Math.floorMod(tickCounter, TRACK_FILL_PERIOD_TICKS) == TRACK_FILL_PHASE_OFFSET) {
            for (List<Trains.Carriage> train : trainsById.values()) {
                Trains.Carriage tail = Trains.tail(train);
                if (tail != null) {
                    TrackGenerator.fillRenderDistance(level, tail.ship(), tail.provider());
                }
            }
        }
        long tAfterTracks = System.nanoTime();

        // Deferred upside-down-mirror drain: a train-fall BACKSTOP (force-apply the chunks under/ahead of
        // the train, bypassing the budget, so the flipped corridor is never missing) + a nanoTime-budgeted
        // nearest-first drain of streaming scenery, so the ~7 ms/chunk mirror is spread across ticks
        // instead of spiking the generation tick. See WorldUpsideDownEvents / project_upside_down_perf.
        drainPendingMirrors(level, trainsById);   // self-logs [ud-drain]; timed below for [stuck.timing]
        long tAfterMirror = System.nanoTime();

        // Tunnel runtime drain removed — tunnels are now generated entirely
        // at worldgen time via TunnelGenerator.placeTunnelStampsAtWorldgen.
        long tAfterTunnels = System.nanoTime();

        long totalMs = (tAfterTunnels - t0) / 1_000_000;
        // Throttled: on a lagging machine every tick crosses the threshold, and a line per tick was
        // itself part of the cost. slowTicks= counts the slow ticks the window's one line stands for.
        long appenderMs = (tAfterAppender - t0) / 1_000_000;
        java.util.OptionalLong slowAppenderTicks = appenderMs >= STUCK_APPENDER_THRESHOLD_MS
            ? STUCK_APPENDER_LOG.record() : java.util.OptionalLong.empty();
        if (slowAppenderTicks.isPresent()) {
            // cpu= is the server thread's own CPU over the appender: far below appender= means the machine
            // was busy, not that the mod did that much work.
            AsyncPerfLog.debug(PERF_LOGGER, "[stuck.appender] tick={} appender={}ms cpu={}ms {} slowTicks={}",
                level.getGameTime(), appenderMs, (cAfterAppender - c0) / 1_000_000, AppenderPhases.summary(),
                slowAppenderTicks.getAsLong());
        }
        java.util.OptionalLong slowTicks = totalMs >= STUCK_TIMING_THRESHOLD_MS
            ? STUCK_TIMING_LOG.record() : java.util.OptionalLong.empty();
        if (slowTicks.isPresent()) {
            int totalCarriages = 0;
            for (List<Trains.Carriage> train : trainsById.values()) totalCarriages += train.size();
            int nearCarriages = countNearCarriages(level, trainsById);
            AsyncPerfLog.debug(PERF_LOGGER, 
                "[stuck.timing] tick={} total={}ms appender={}ms overlay={}ms find={}ms kill={}ms wedged={}ms sweep={}ms tracks={}ms mirror={}ms tunnels={}ms trains={} carriages={} near={} killed={} broke={} slowTicks={}",
                level.getGameTime(), totalMs,
                (tAfterAppender - t0) / 1_000_000,
                (tAfterOverlay - tAfterAppender) / 1_000_000,
                (tAfterFindTrains - tAfterOverlay) / 1_000_000,
                (tAfterKill - tAfterFindTrains) / 1_000_000,
                (tAfterWedged - tAfterKill) / 1_000_000,
                (tAfterFluid - tAfterWedged) / 1_000_000,
                (tAfterTracks - tAfterFluid) / 1_000_000,
                (tAfterMirror - tAfterTracks) / 1_000_000,
                (tAfterTunnels - tAfterMirror) / 1_000_000,
                trainsById.size(), totalCarriages, nearCarriages, killVictims, blocksBroken, slowTicks.getAsLong());
        }
        tickCounter++;
    }

    /**
     * Deferred upside-down-mirror maintenance, run once per level tick while trains are present:
     * <ol>
     *   <li><b>Backstop</b> — force-apply (no budget) every marked chunk overlapping each train's footprint
     *       plus a forward slab, so the train never rides onto an un-mirrored (corridor-less) chunk.</li>
     *   <li><b>Budgeted drain</b> — apply the remaining marked chunks nearest-first under
     *       {@link #MIRROR_DRAIN_BUDGET_NANOS}, so streaming scenery is mirrored smoothly.</li>
     * </ol>
     * Each applied chunk clears its {@code NEEDS_UPSIDE_DOWN_MIRROR} marker and is resent to trackers.
     * Returns the number of chunks applied this tick (for the timing line).
     */
    private static int drainPendingMirrors(ServerLevel level, Map<UUID, List<Trains.Carriage>> trainsById) {
        long t0 = System.nanoTime();
        DungeonTrainWorldData data = DungeonTrainWorldData.get(level);
        java.util.Set<Long> pending = data.pendingMirrorChunks();
        java.util.Set<Long> ready = data.readyMirrorChunks();
        int applied = 0;

        // (1) Backstop: checks the marker directly (not queue membership) so it is robust even right after
        // a server restart, before the chunk's reload re-enqueue/promotion has fired — hence it stays
        // fully independent of the READY set (the safety guarantee that a promotion bug can never drop the
        // train into the void).
        for (List<Trains.Carriage> train : trainsById.values()) {
            applied += forceApplyMirrorAroundTrain(level, train, data);
        }
        if (pending.isEmpty()) { logDrain(level, applied, pending, ready, t0); return applied; }

        // Debug A/B: legacy mode drains the full pending set (pre-fix behaviour) for direct comparison.
        boolean legacy = mirrorDrainLegacy;

        if (!legacy) {
            // (1b) MANDATORY reconcile (insurance): if the READY set has drained empty but pending chunks
            // remain, re-scan pending once for any now-appliable chunk the Load-driven promotion may have
            // missed (defensive against a chunk that is loaded but whose ChunkEvent.Load we didn't observe).
            // Rare + only-when-idle → ~1% of the old every-tick full scan. This is why the frontier ring no
            // longer costs per-tick CPU yet can never be permanently stranded.
            if (ready.isEmpty() && level.getGameTime() % MIRROR_RECONCILE_PERIOD_TICKS == 0) {
                for (Long key : new java.util.ArrayList<>(pending)) {
                    int cx = ChunkPos.getX(key);
                    int cz = ChunkPos.getZ(key);
                    // A chunk that unloaded behind the train can never satisfy neighboursFull from
                    // here, and the durable marker is the chunk attachment — a reload re-enqueues it.
                    // Same rule the budgeted drain applies; without it the frontier ring is forever.
                    if (level.getChunkSource().getChunkNow(cx, cz) == null) {
                        data.removeMirrorChunk(key);
                        continue;
                    }
                    if (WorldUpsideDownEvents.neighboursFull(level, cx, cz)) {
                        data.promoteMirrorChunk(key);
                    }
                }
            }
            if (ready.isEmpty()) { logDrain(level, applied, pending, ready, t0); return applied; }
        }

        // (2) Budgeted drain — the READY set (fast path) or the full pending set (legacy A/B) — nearest-first
        // by the
        // first train's footprint centre (typically one train; the backstop already covers every train's
        // own path, so ordering only affects scenery smoothness).
        double refX = 0, refZ = 0;
        boolean haveRef = false;
        for (List<Trains.Carriage> train : trainsById.values()) {
            if (train.isEmpty()) continue;
            AABB a = CarriageFootprint.activeWorldAABB(train);
            refX = (a.minX + a.maxX) * 0.5;
            refZ = (a.minZ + a.maxZ) * 0.5;
            haveRef = true;
            break;
        }
        if (!haveRef) {                                       // no resident train → order by nearest player
            List<? extends Player> players = level.players();
            if (!players.isEmpty()) {
                Player p = players.get(0);
                refX = p.getX();
                refZ = p.getZ();
                haveRef = true;
            }
        }
        Long[] keys = (legacy ? pending : ready).toArray(new Long[0]);
        if (haveRef) {
            final double fx = refX, fz = refZ;
            java.util.Arrays.sort(keys, java.util.Comparator.comparingDouble(k -> {
                double dx = (ChunkPos.getX(k) * 16 + 8) - fx;
                double dz = (ChunkPos.getZ(k) * 16 + 8) - fz;
                return dx * dx + dz * dz;
            }));
        }
        var cache = level.getChunkSource();
        long deadline = System.nanoTime() + MIRROR_DRAIN_BUDGET_NANOS;
        for (Long key : keys) {
            if (System.nanoTime() >= deadline) break;
            int cx = ChunkPos.getX(key);
            int cz = ChunkPos.getZ(key);
            LevelChunk chunk = cache.getChunkNow(cx, cz);
            if (chunk == null) { data.removeMirrorChunk(key); continue; }                 // unloaded → reload re-enqueues
            if (!chunk.hasData(ModDataAttachments.NEEDS_UPSIDE_DOWN_MIRROR.get())) { data.removeMirrorChunk(key); continue; } // already applied (e.g. backstop)
            if (!WorldUpsideDownEvents.neighboursFull(level, cx, cz)) {
                if (!legacy) data.demoteMirrorChunk(key);  // ready path: neighbour unloaded since promotion → wait
                continue;                                  // legacy path: leave in pending, re-check next tick (the pre-fix waste)
            }
            WorldUpsideDownEvents.applyMirrorAndResend(level, chunk);
            data.removeMirrorChunk(key);
            applied++;
        }
        logDrain(level, applied, pending, ready, t0);
        return applied;
    }

    /** Accumulated drain cost (ns) over the current {@code [ud-drain.win]} window. */
    private static long winDrainNanos = 0L;
    /** Chunks applied over the current {@code [ud-drain.win]} window. */
    private static int winApplied = 0;

    /**
     * Periodic DEBUG lines for the deferred-mirror drain (fires from either call site — train-present or
     * not). {@code [ud-drain]} keeps the original applied-gated per-second shape; {@code [ud-drain.win]}
     * reports the drain's TOTAL cost per 40-tick window even when nothing applies — the steady-state
     * frontier-ring waste is exactly the applied==0 case, so a window line is the only way to A/B it
     * (drives the {@code mirror-drain legacy|ready} comparison).
     */
    private static void logDrain(ServerLevel level, int applied, java.util.Set<Long> pending, java.util.Set<Long> ready, long t0) {
        long elapsed = System.nanoTime() - t0;
        winDrainNanos += elapsed;
        winApplied += applied;
        if (applied > 0 && level.getGameTime() % 20 == 0 && JITTER_LOGGER.isDebugEnabled()) {
            JITTER_LOGGER.debug("[ud-drain] mirrored={} backlog={} ready={} ms={}",
                applied, pending.size(), ready.size(), String.format("%.2f", elapsed / 1_000_000.0));
        }
        if (level.getGameTime() % MSPT_LOG_PERIOD_TICKS == 0) {
            // A window whose drain cost rounds to 0.00 ms with nothing applied says nothing (and
            // repeats per dimension every 2 s); any window with measurable cost still logs, which
            // keeps the applied==0 frontier-waste case the A/B reads.
            if (winApplied > 0 || winDrainNanos >= UD_DRAIN_WIN_IDLE_NANOS) {
                AsyncPerfLog.debug(PERF_LOGGER, "[ud-drain.win] mode={} totalMs={} applied={} backlog={} ready={}",
                    mirrorDrainLegacy ? "legacy" : "ready",
                    String.format("%.2f", winDrainNanos / 1_000_000.0),
                    winApplied, pending.size(), ready.size());
            }
            winDrainNanos = 0L;
            winApplied = 0;
        }
    }

    /**
     * Force-apply every marked, neighbour-FULL chunk overlapping this train's footprint plus a
     * {@link #MIRROR_BACKSTOP_AHEAD_BLOCKS} forward slab (along velocity) — bypassing the drain budget.
     * The mirror lays the train's corridor floor, so an un-applied chunk under/ahead of the train would
     * drop it into the void; this closes that window. Bounded to the few chunks actually under/ahead of
     * the train, never the whole generation burst.
     */
    private static int forceApplyMirrorAroundTrain(ServerLevel level, List<Trains.Carriage> train, DungeonTrainWorldData data) {
        if (train.isEmpty()) return 0;
        AABB aabb = CarriageFootprint.activeWorldAABB(train);
        if (aabb.getXsize() <= 0 || aabb.getYsize() <= 0 || aabb.getZsize() <= 0) return 0;
        Trains.Carriage lead = Trains.lead(train);
        Vector3dc vel = lead != null ? lead.provider().getTargetVelocity() : null;
        double ex = vel != null ? Math.signum(vel.x()) * MIRROR_BACKSTOP_AHEAD_BLOCKS : 0.0;
        double ez = vel != null ? Math.signum(vel.z()) * MIRROR_BACKSTOP_AHEAD_BLOCKS : 0.0;
        int minCX = Math.floorDiv((int) Math.floor(Math.min(aabb.minX, aabb.minX + ex)), 16);
        int maxCX = Math.floorDiv((int) Math.floor(Math.max(aabb.maxX, aabb.maxX + ex)), 16);
        int minCZ = Math.floorDiv((int) Math.floor(Math.min(aabb.minZ, aabb.minZ + ez)), 16);
        int maxCZ = Math.floorDiv((int) Math.floor(Math.max(aabb.maxZ, aabb.maxZ + ez)), 16);
        var cache = level.getChunkSource();
        int applied = 0;
        for (int cz = minCZ; cz <= maxCZ; cz++) {
            for (int cx = minCX; cx <= maxCX; cx++) {
                LevelChunk chunk = cache.getChunkNow(cx, cz);
                if (chunk == null || !chunk.hasData(ModDataAttachments.NEEDS_UPSIDE_DOWN_MIRROR.get())) continue;
                if (!WorldUpsideDownEvents.neighboursFull(level, cx, cz)) continue;
                WorldUpsideDownEvents.applyMirrorAndResend(level, chunk);
                data.removeMirrorChunk(ChunkPos.asLong(cx, cz));
                applied++;
            }
        }
        return applied;
    }

    /**
     * Count carriages within {@link #PHYSICS_NEAR_RADIUS} of any player — the
     * subset that plausibly needs a live physics body. Called only when a
     * {@code [stuck.timing]} line is about to log (slow ticks), so it adds no
     * steady-state cost. Distance is point-to-AABB (zero when the player is
     * inside the box). Skips non-resident (culled) carriages, whose
     * {@link ManagedShip#worldAABB()} is a stale last-known box (see
     * {@code project_stale_ghost_aabb_collision}).
     */
    private static int countNearCarriages(ServerLevel level, Map<UUID, List<Trains.Carriage>> trainsById) {
        List<? extends Player> players = level.players();
        if (players.isEmpty()) return 0;
        int near = 0;
        for (List<Trains.Carriage> train : trainsById.values()) {
            for (Trains.Carriage carriage : train) {
                ManagedShip ship = carriage.ship();
                if (!ship.isResident()) continue;
                AABBdc box = ship.worldAABB();
                for (Player p : players) {
                    double dx = p.getX() - Mth.clamp(p.getX(), box.minX(), box.maxX());
                    double dy = p.getY() - Mth.clamp(p.getY(), box.minY(), box.maxY());
                    double dz = p.getZ() - Mth.clamp(p.getZ(), box.minZ(), box.maxZ());
                    if (dx * dx + dy * dy + dz * dz <= PHYSICS_NEAR_RADIUS_SQ) {
                        near++;
                        break;
                    }
                }
            }
        }
        return near;
    }

    /**
     * Per-cell pass over each resident carriage's footprint: the columns it has just moved onto every
     * tick, the whole footprint every few ticks ({@link SweepWindow}). Each cell read does two things with one
     * {@link LevelChunk#getBlockState} read:
     *
     * <ol>
     *   <li><b>Break</b> any world block the carriage body is passing through — with drops, break
     *       particles and break sound ({@link #breakBlock}). The train is kinematic (it teleports
     *       rather than colliding), and the corridor is normally pre-cleared at worldgen and re-swept
     *       at chunk load, so this only finds blocks that appeared afterwards: a player-built wall
     *       across the tracks, a grown tree, a structure outside the swept corridor. Without this they
     *       were silently phased through. Gated on {@link DungeonTrainWorldData#getEffectiveBreakBlocksOnContact()}
     *       (read once here, never per cell) and budgeted by {@link #MAX_BLOCK_BREAKS_PER_TICK}.</li>
     *   <li><b>Displace fluid</b> from cells the break pass left alone, so a moving train stays dry
     *       instead of dragging the water it sweeps over (see
     *       {@link games.brennan.dungeontrain.ship.TrainFluidBarrier}).</li>
     * </ol>
     *
     * <p>The two share byte-identical geometry — same AABB, same centre test, same chunk guard — so
     * running them as one pass halves the traversal cost versus a second sweep.</p>
     *
     * <p><b>Never blocks on chunk loading.</b> Each column's chunk is resolved once per sweep through
     * the non-blocking {@code getChunkNow} ({@link ChunkColumnCache}); a column whose chunk is not yet
     * FULL is skipped, and a write whose neighbour sits across an edge into such a chunk is deferred.
     * The previous {@code hasChunkAt} guard passed for chunks still generating ahead of the train,
     * and the {@code getBlockState} after it then parked the server thread until they finished
     * (a 377 ms {@code [sweep.perf] maxMs} in a player log).</p>
     *
     * <p><b>The train never eats its own rails.</b> Carriage voxels occupy {@code trainY ..
     * trainY+height-1} while the rails sit at {@code railY = trainY-1} and the bed at {@code trainY-2}
     * ({@link games.brennan.dungeontrain.track.TrackGeometry}), and rotation is forced to identity
     * every tick, so the AABB's {@code minY} is exactly {@code trainY} and the centre test already
     * rejects the rail row ({@code trainY-0.5} is below the box). {@code hardFloorY} re-states that
     * invariant as an explicit guard rather than leaving it resting on a float landing precisely on an
     * integer — any future Y-offset, bounding-box pad or derailment rotation would otherwise silently
     * turn "safe" into "the train destroys the track it is riding on".</p>
     *
     * <p>Returns the number of blocks broken, for the {@code [stuck.timing]} {@code broke=} field.</p>
     *
     * <p>Uses each carriage's own {@link ManagedShip#worldAABB()} (not the
     * train union) so the kept-dry region matches the
     * {@code FlowingFluidExternalWaterMixin} veto exactly — gaps <em>between</em>
     * carriages stay water-permeable and surrounding water flows around the
     * train. Culled carriages are skipped: a stale wrapper reports a frozen
     * last-known AABB (see {@code project_stale_ghost_aabb_collision}).</p>
     *
     * <p>Cost is dominated by the {@link ServerLevel#getFluidState} scan
     * (~441 cells/carriage); the {@code setBlock} only fires the first tick a
     * cell is enveloped, because the veto then keeps it air. Clears are
     * neighbour-notifying (not via {@code SilentBlockOps}, which suppresses
     * neighbour updates) so the wake refills with water once a cell exits the
     * AABB behind the train; fluids drop nothing, so drop-suppression is moot.</p>
     */
    private static int sweepFootprint(ServerLevel level, List<Trains.Carriage> train, int breakBudget) {
        DungeonTrainWorldData data = DungeonTrainWorldData.get(level);
        boolean breakBlocks = data.getEffectiveBreakBlocksOnContact();
        // Rail floor comes from WORLD DATA, not from provider.getTrackGeometry(): that field is only
        // ever set on the SEED carriage (TrainAssembler.spawnTrain), while every group the appender
        // adds leaves it null — so deriving the floor per-carriage disabled breaking on all of them.
        // TrackGeometry.from(dims, trainY) is the canonical derivation the worldgen corridor carve
        // and ~15 other call sites already use, so this floor agrees with the geometry that cleared
        // the corridor in the first place. Level-wide, so it is computed once per sweep.
        int hardFloorY = breakFloorY(TrackGeometry.from(data.dims(), data.getTrainY()));
        int broke = 0;
        int cells = 0;
        int nonAir = 0;
        BlockPos firstBreak = null;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        // Never block on chunk loading: see ChunkColumnCache for why hasChunkAt + getBlockState did.
        ChunkColumnCache<LevelChunk> chunks = new ChunkColumnCache<>(level.getChunkSource()::getChunkNow);
        long gameTime = level.getGameTime();
        for (Trains.Carriage carriage : train) {
            ManagedShip ship = carriage.ship();
            if (!ship.isResident()) continue;
            perfCarriages++;
            // Carriages a player has built on take the slower lookup that can tell their blocks from
            // the train's (see PlayerPlacedTrainBlocks); every other carriage pays nothing extra.
            ServerSubLevel playerBuilt = ship instanceof SableManagedShip sableShip
                && sableShip.subLevel() != null
                && PlayerPlacedTrainBlocks.hasAny(sableShip.subLevel().getUniqueId())
                ? sableShip.subLevel() : null;

            AABBdc box = ship.worldAABB();
            int minY = Mth.floor(box.minY());
            int maxY = Mth.floor(box.maxY());
            // Only the columns the box has just moved onto, and the whole footprint every few ticks
            // (see SweepWindow). The cell tests below are unchanged, so a column read here is judged
            // exactly as it was when every column was read every tick.
            SweepWindow.Box now = new SweepWindow.Box(
                box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ());
            SweptBox before = lastSwept.put(ship.subLevelId(), new SweptBox(now, gameTime));
            SweepWindow.Columns cols = SweepWindow.pick(
                before == null ? null : before.box(), now, SweepWindow.fullDue(gameTime, ship.id()));
            if (cols.isEmpty()) continue;
            if (cols.equals(SweepWindow.full(now))) perfFullSweeps++;

            for (int x = cols.minX(); x <= cols.maxX(); x++) {
                for (int z = cols.minZ(); z <= cols.maxZ(); z++) {
                    // Resolved once per column and never force-loaded or waited on: a chunk still
                    // generating ahead of the train is skipped this tick and swept once it is FULL.
                    LevelChunk chunk = chunks.get(x, z);
                    if (chunk == null) {
                        perfUnloadedCols++;
                        continue;
                    }
                    for (int y = minY; y <= maxY; y++) {
                        // Match the veto's predicate: a cell belongs to the
                        // carriage iff its centre is inside the AABB.
                        if (!box.containsPoint(x + 0.5, y + 0.5, z + 0.5)) continue;
                        cursor.set(x, y, z);
                        cells++;
                        BlockState state = chunk.getBlockState(cursor);
                        // Fast-out on air: the overwhelming majority of cells in a cleared corridor,
                        // and cheaper than the getFluidState() the fluid pass used to do on each.
                        if (state.isAir()) continue;
                        nonAir++;
                        // A collision needs a solid thing on BOTH sides.
                        //
                        // World side: only a block with a real collision shape is something the train
                        // can hit. Flowers, grass, torches and the like are brushed past untouched;
                        // water's shape is empty too, so it falls through to the fluid path below
                        // exactly as before.
                        //
                        // Train side: the carriage must actually HAVE a block here. worldAABB is a
                        // coarse box and a carriage is not solid — a flatbed is mostly open air
                        // inside its own bounding box — so without this a block drifting through
                        // that empty space would break with nothing having touched it.
                        //
                        // Ordered cheap-first, twice over. canBreakAt settles the int-only questions
                        // (enabled / above rails / budget left) so a switched-off feature, a spent
                        // budget or a below-floor cell costs nothing beyond the air test. Only then
                        // the world-side shape query, and only then the sub-level lookup — which in
                        // a cleared corridor therefore runs ~never.
                        //
                        // A carriage with player-added blocks can act even when terrain breaking is off
                        // or the cell is below the rail floor: its player blocks break OFF on contact
                        // (contactAction), which never touches the world block.
                        ContactAction action = ContactAction.NONE;
                        boolean mayAct = canBreakAt(breakBlocks, y, hardFloorY, broke, breakBudget)
                            || (playerBuilt != null && broke < breakBudget);
                        if (mayAct && !state.getCollisionShape(level, cursor).isEmpty()) {
                            perfLookups++;
                            if (playerBuilt == null) {
                                boolean collide = !CarriageDeck.blockAt(ship, cursor).isAir();
                                action = contactAction(breakBlocks, collide, false, y, hardFloorY, broke, breakBudget);
                            } else {
                                BlockPos local = CarriageDeck.shipLocal(ship, cursor);
                                boolean collide = !CarriageDeck.blockInPlot(playerBuilt.getPlot(), local).isAir();
                                boolean playerPlaced = collide && PlayerPlacedTrainBlocks.isPlayerPlaced(playerBuilt, local);
                                action = contactAction(breakBlocks, collide, playerPlaced, y, hardFloorY, broke, breakBudget);
                                if (action == ContactAction.BREAK_OFF) {
                                    // The world block stands; the player's block is what gives.
                                    if (PlayerBlockBreakOff.breakOff(level, ship, playerBuilt, local, cursor.immutable())) broke++;
                                    continue;
                                }
                            }
                        }

                        boolean breakIt = action == ContactAction.BREAK_TERRAIN;
                        if (!breakIt && state.getFluidState().isEmpty()) continue;
                        // Both writes notify neighbours, and vanilla reads each neighbour through the
                        // blocking Level.getBlockState — on a chunk edge that can be a chunk still
                        // loading. Defer the write (retried next tick while the cell is still in the
                        // footprint) rather than drop the notification the wake refill depends on.
                        // (BREAK_OFF above needs no guard: it writes the carriage's plot chunk without
                        // neighbour updates and only plays the break effect at the world position.)
                        if (!chunks.neighboursLoaded(x, z)) {
                            perfDeferredWrites++;
                            continue;
                        }
                        if (breakIt) {
                            // Breaking leaves air (or the legacy fluid of a submerged block), so this
                            // cell needs no fluid displacement afterwards.
                            if (breakBlock(level, cursor)) {
                                if (broke == 0) firstBreak = cursor.immutable();
                                broke++;
                            }
                            continue;
                        }
                        clearFluid(level, cursor, state);
                    }
                }
            }
        }
        perfCells += cells;
        perfNonAir += nonAir;
        if (broke > 0) logBreaks(level, broke, firstBreak);
        return broke;
    }

    /**
     * Whether a once-per-{@link #BREAK_LOG_THROTTLE_TICKS} log line should be suppressed, given when
     * it last fired and the current game time.
     *
     * <p>{@code last == NEVER_LOGGED} must be handled explicitly rather than by arithmetic: the
     * obvious {@code now - last < THROTTLE} <b>overflows</b> for {@code last = Long.MIN_VALUE},
     * wrapping to a large negative value that is always under the threshold — so the line is
     * suppressed forever and never fires even once. That silently disabled both the break log and
     * {@code [sweep.diag]} (36 blocks broken, zero lines emitted) until {@code [sweep.perf]}, which
     * does not use this path, exposed it. Pure function — unit-tested.</p>
     */
    static boolean throttled(long last, long now) {
        if (last == NEVER_LOGGED) return false;
        return now >= last && now - last < BREAK_LOG_THROTTLE_TICKS;
    }

    /**
     * Forget boxes of carriages not swept for a while (unloaded, or left over from another world, whose
     * clock may be behind this one's). Cheap: runs once per {@link #SWEPT_BOX_KEEP_TICKS}.
     */
    private static void pruneSweptBoxes(long gameTime) {
        if (lastSwept.isEmpty() || gameTime % SWEPT_BOX_KEEP_TICKS != 0) return;
        lastSwept.values().removeIf(b -> Math.abs(gameTime - b.gameTime()) > SWEPT_BOX_KEEP_TICKS);
    }

    /** Fold one tick's footprint-sweep cost into the {@code [sweep.perf]} window. */
    private static void recordSweepPerf(long nanos, int broke) {
        perfNanos += nanos;
        if (nanos > perfMaxNanos) perfMaxNanos = nanos;
        perfBreaks += broke;
        perfTicks++;
    }

    /**
     * Emit and reset the {@code [sweep.perf]} window (DEBUG, same 2s cadence as {@code [mspt]}).
     *
     * <p>Exists to decide, from data rather than argument, whether the footprint sweep needs the
     * "deeper" optimisation: hoisting the {@code worldToShip} pose transform and the plot chunk map
     * to once-per-carriage instead of once-per-lookup.</p>
     *
     * <p>How to read it. {@code avgMs}/{@code maxMs} are the whole sweep (block-breaking AND the
     * pre-existing fluid displacement) against a 50 ms tick budget. {@code lookups} is the count of
     * {@link games.brennan.dungeontrain.ship.CarriageDeck#blockAt} calls — the only expensive thing
     * block-breaking added, and the number the deeper fix would attack.</p>
     *
     * <ul>
     *   <li>{@code lookups/tick ~0} — the expected steady state. The deeper fix would optimise work
     *       that isn't happening; don't bother.</li>
     *   <li>{@code lookups/tick} in the hundreds while {@code avgMs} stays well under ~1 ms — still
     *       not worth it.</li>
     *   <li>{@code avgMs} climbing with {@code lookups} — that is the case the deeper fix targets.</li>
     * </ul>
     *
     * <p>{@code cells} is the baseline traversal (unchanged by this feature) and is the control: if
     * {@code avgMs} is high while {@code lookups} is ~0, the cost is the pre-existing per-cell walk,
     * not the collision check, and hoisting the pose transform would fix nothing.</p>
     */
    private static void logSweepPerf(ServerLevel level) {
        if (perfTicks == 0) return;
        AsyncPerfLog.debug(PERF_LOGGER, "[sweep.perf] dim={} breaking={} ticks={} avgMs={} maxMs={} cells/tick={} nonAir/tick={} lookups/tick={} breaks={} unloadedCols/tick={} deferred={} carriages/tick={} fullSweeps/tick={}",
            level.dimension().location(),
            DungeonTrainWorldData.get(level).getEffectiveBreakBlocksOnContact() ? "ON" : "OFF",
            perfTicks,
            String.format("%.3f", perfNanos / 1_000_000.0 / perfTicks),
            String.format("%.3f", perfMaxNanos / 1_000_000.0),
            perfCells / perfTicks, perfNonAir / perfTicks, perfLookups / perfTicks, perfBreaks,
            perfUnloadedCols / perfTicks, perfDeferredWrites,
            perfCarriages / perfTicks, perfFullSweeps / perfTicks);
        resetSweepPerfWindow();
    }

    /**
     * Discard the current {@code [sweep.perf]} accumulator window.
     *
     * <p>Called after each report, and by {@code /dungeontrain breakblocks} when the feature is
     * toggled — otherwise the window straddling the flip would average ON and OFF ticks together and
     * quietly understate the difference, which is the one thing an A/B must not do.</p>
     */
    public static void resetSweepPerfWindow() {
        perfNanos = 0;
        perfMaxNanos = 0;
        perfCells = 0;
        perfNonAir = 0;
        perfLookups = 0;
        perfBreaks = 0;
        perfUnloadedCols = 0;
        perfDeferredWrites = 0;
        perfCarriages = 0;
        perfFullSweeps = 0;
        perfTicks = 0;
    }

    /**
     * Throttled visible record that the train broke something. Fires at INFO at most once per
     * {@link #BREAK_LOG_THROTTLE_TICKS} per level, and only on a tick that actually broke a block, so
     * a healthy ride stays silent while a contact is verifiable straight from {@code latest.log}.
     *
     * <p>Exists because the block-break count also rides on {@code [stuck.timing]}, which is
     * debug-level AND gated on slow ticks — silent in a healthy session, so its absence could not
     * distinguish "nothing was in the way" from "the feature is broken". It could not, in fact: the
     * feature shipped inert behind a null-geometry floor and this line is what makes that visible.</p>
     */
    private static void logBreaks(ServerLevel level, int broke, BlockPos firstBreak) {
        long now = level.getGameTime();
        if (throttled(lastBreakLogTick, now)) return;
        lastBreakLogTick = now;
        JITTER_LOGGER.debug("[sweep.break] broke={} first={}", broke, firstBreak);
    }

    /**
     * Lowest Y {@link #sweepFootprint} may break at, for a carriage riding {@code geometry}: one above
     * the rail row, so the train can never destroy the track it is riding on (nor the bed below it).
     *
     * <p>Null geometry — a carriage whose track geometry has not been assigned yet — returns
     * {@link Integer#MAX_VALUE}, disabling breaking for that carriage entirely. Failing closed is the
     * right default here: guessing a floor risks eating the track, while skipping a tick or two of
     * breaking costs nothing (the cell is retried next tick). Pure function — unit-tested.</p>
     */
    static int breakFloorY(TrackGeometry geometry) {
        return geometry != null ? geometry.railY() + 1 : Integer.MAX_VALUE;
    }

    /**
     * Whether {@link #sweepFootprint} should break the (already known non-air) block at height
     * {@code y}: the feature must be enabled for this world, the block must actually {@code collide}
     * with the carriage, the cell must sit at or above {@code hardFloorY} ({@link #breakFloorY}), and
     * the level-wide per-tick budget must not be spent. Pure function — unit-tested.
     *
     * <p>{@code collide} is what makes this a <em>collision</em> rather than a blanket sweep: only a
     * block with a real collision shape is something the train could hit. Flowers, tall grass, torches
     * and the like have an empty collision shape and are brushed past untouched, as is water (which
     * falls through to the fluid-displacement path instead).</p>
     */
    /**
     * The CHEAP half of {@link #shouldBreak}: everything decidable from ints and a flag, with no
     * block or sub-level lookup — feature enabled, cell at or above {@code hardFloorY}, budget left.
     *
     * <p>Split out so the sweep can gate the EXPENSIVE half on it. Establishing {@code collide}
     * costs a collision-shape query plus a Sable sub-level lookup
     * ({@link games.brennan.dungeontrain.ship.CarriageDeck#blockAt}); doing that before these three
     * ints meant paying full price per non-air cell even when the feature was switched off, the
     * per-tick budget was already spent, or the cell was below the rails and could never break.
     * Pure function — unit-tested.</p>
     */
    static boolean canBreakAt(boolean enabled, int y, int hardFloorY, int broke, int budget) {
        return enabled && y >= hardFloorY && broke < budget;
    }

    static boolean shouldBreak(boolean enabled, boolean collide, int y, int hardFloorY, int broke, int budget) {
        return canBreakAt(enabled, y, hardFloorY, broke, budget) && collide;
    }

    /** What {@link #sweepFootprint} does about a solid world block overlapping a carriage cell. */
    enum ContactAction {
        /** Nothing touches, or the gate is shut. */
        NONE,
        /** A train-built block hit the world block: the world block breaks ({@link #shouldBreak}). */
        BREAK_TERRAIN,
        /** A player-added block hit the world block: the player's block breaks off the train. */
        BREAK_OFF
    }

    /**
     * The collision rule, both ways round. A train-built carriage block breaks terrain exactly as
     * {@link #shouldBreak} always has. A player-added one ({@code playerPlaced}) does the opposite:
     * it is the thing that breaks, whatever the per-world terrain toggle says and even below the rail
     * floor — the floor protects the track, which a player block breaking off never touches. Both
     * share the per-tick budget. Pure function — unit-tested.
     */
    static ContactAction contactAction(boolean terrainEnabled, boolean collide, boolean playerPlaced,
                                       int y, int hardFloorY, int broke, int budget) {
        if (!collide || broke >= budget) return ContactAction.NONE;
        if (playerPlaced) return ContactAction.BREAK_OFF;
        return shouldBreak(terrainEnabled, true, y, hardFloorY, broke, budget)
            ? ContactAction.BREAK_TERRAIN : ContactAction.NONE;
    }

    /**
     * Destroy the world block at {@code pos} the way a player would see it break: break particles and
     * break sound (vanilla's {@code LevelEvent} 2001) plus full drops, including a container's
     * contents. Returns whether a block was actually destroyed.
     *
     * <p>{@link ServerLevel#destroyBlock(BlockPos, boolean)} is deliberately chosen over
     * {@code Block.dropResources} + {@code setBlock}: it is the single call that fires the effect
     * event, captures the block entity for the drop, and replaces the block with
     * {@code fluidState.createLegacyBlock()} so a submerged block leaves water behind rather than a
     * vacuum. It is equally deliberately NOT {@code SilentBlockOps}, whose whole purpose is to
     * suppress the drops and updates this path wants.</p>
     *
     * <p>Note it does not fire {@code BlockEvent.BreakEvent} (that comes from
     * {@code ServerPlayerGameMode}), so the mod's own break listeners are not spuriously triggered by
     * the train.</p>
     */
    private static boolean breakBlock(ServerLevel level, BlockPos pos) {
        return level.destroyBlock(pos.immutable(), true);
    }

    /**
     * Remove the fluid at {@code pos}: a pure liquid block becomes air; a
     * waterlogged solid is de-waterlogged in place (never deleted — e.g. a
     * waterloggable track-bed block must keep its block). Neighbour-notifying
     * so adjacent fluid re-evaluates (wake refill).
     */
    private static void clearFluid(ServerLevel level, BlockPos pos, BlockState state) {
        BlockPos immut = pos.immutable();
        if (state.getBlock() instanceof LiquidBlock) {
            level.setBlock(immut, Blocks.AIR.defaultBlockState(),
                Block.UPDATE_CLIENTS | Block.UPDATE_NEIGHBORS);
        } else if (state.hasProperty(BlockStateProperties.WATERLOGGED)
            && state.getValue(BlockStateProperties.WATERLOGGED)) {
            level.setBlock(immut, state.setValue(BlockStateProperties.WATERLOGGED, Boolean.FALSE),
                Block.UPDATE_CLIENTS | Block.UPDATE_NEIGHBORS);
        }
    }

    /**
     * Wipe non-player entities in the forward look-ahead slab in front of
     * the train — the runway the lead is about to enter. Only entities
     * standing AHEAD of the leading face and within the train's lateral span
     * go ({@link RunwayZone#isInRunway}); anything level with the train —
     * aboard, under it, or on the ground beside it — is spared.
     *
     * <p>The slab geometry: train's full AABB (union across all carriages)
     * extended by {@link #LOOKAHEAD_BLOCKS} along each axis whose velocity
     * component is non-zero.</p>
     */
    private static int killEntitiesAhead(ServerLevel level, List<Trains.Carriage> train) {
        if (train.isEmpty()) return 0;
        AABB aabb = CarriageFootprint.activeWorldAABB(train);
        if (aabb.getXsize() <= 0 || aabb.getYsize() <= 0 || aabb.getZsize() <= 0) return 0;

        // Velocity is shared across all carriages of a train (they advance
        // in lockstep) — read from any carriage, lead is convenient.
        Trains.Carriage lead = Trains.lead(train);
        if (lead == null) return 0;
        Vector3dc velocity = lead.provider().getTargetVelocity();

        double signX = Math.signum(velocity.x());
        double signY = Math.signum(velocity.y());
        double signZ = Math.signum(velocity.z());
        if (signX == 0 && signY == 0 && signZ == 0) return 0; // idle train

        double expX = signX * LOOKAHEAD_BLOCKS;
        double expY = signY * LOOKAHEAD_BLOCKS;
        double expZ = signZ * LOOKAHEAD_BLOCKS;
        AABB expanded = new AABB(
            Math.min(aabb.minX, aabb.minX + expX),
            Math.min(aabb.minY, aabb.minY + expY),
            Math.min(aabb.minZ, aabb.minZ + expZ),
            Math.max(aabb.maxX, aabb.maxX + expX),
            Math.max(aabb.maxY, aabb.maxY + expY),
            Math.max(aabb.maxZ, aabb.maxZ + expZ)
        );

        final AABB train_aabb = aabb;
        List<Entity> victims = level.getEntitiesOfClass(
            Entity.class, expanded,
            // Skip players, dead entities, and anything not actually in the runway ahead of the
            // leading face — see RunwayZone for why the old "centre inside the train box" spare
            // discarded mobs that had walked off onto the ground beside or under the train. Also
            // skip anything tagged as carriage contents: the tag is the most reliable identity for
            // "this is one of ours; do not kill."
            e -> !(e instanceof Player) && e.isAlive()
                && RunwayZone.isInRunway(
                    train_aabb.minX, train_aabb.minY, train_aabb.minZ,
                    train_aabb.maxX, train_aabb.maxY, train_aabb.maxZ,
                    LOOKAHEAD_BLOCKS, signX, signY, signZ,
                    e.getX(), e.getY(), e.getZ(), e.getBoundingBox().minY, e.getBoundingBox().maxY)
                // Items get a wider spare box than everything else. sweepFootprint breaks blocks
                // strictly inside train_aabb, so its drops start inside the sparing region — but a
                // drop from the frontmost cell column pops with a small outward velocity and can
                // cross maxX into this slab before the train catches up. Inflating for items only
                // keeps train-broken drops collectable without sparing mobs on the runway.
                && !(e instanceof ItemEntity
                    && train_aabb.inflate(ITEM_SPARE_INFLATE).contains(e.getX(), e.getY(), e.getZ()))
                && !isCarriageContentsEntity(e)
                // Spare items a player tossed, dropped on death, or earned from a kill: they
                // stay on the track to be picked up. See PlayerDropMarker.
                && !PlayerDropMarker.isPlayerDrop(e)
                // Spare a pearl, arrow or trident flying at the front of the train.
                && !ThrownOrShot.is(e)
                // Spare train passengers (e.g. PlayerMob): they fall off
                // carriages by design and recover, so kill-ahead must not
                // discard them on contact. See isTrainPassenger.
                && !isTrainPassenger(e)
                // A summoned minion catches its owner up by itself.
                && !games.brennan.dungeonperks.perks.effects.warlock.minion.Minions.isMinion(e)
        );
        for (Entity e : victims) {
            e.discard();
        }
        return victims.size();
    }

    /**
     * Returns {@code true} if {@code entity}'s tag set contains any
     * {@code dungeontrain_contents_pidx_*} marker (see
     * {@link CarriageContentsPlacer#DT_CONTENTS_TAG_PREFIX}). Cheap: the
     * tag set is usually empty, and our prefix check exits early on a
     * non-match.
     */
    private static boolean isCarriageContentsEntity(Entity entity) {
        for (String tag : entity.getTags()) {
            if (tag.startsWith(CarriageContentsPlacer.DT_CONTENTS_TAG_PREFIX)) return true;
        }
        return false;
    }

    /**
     * Returns {@code true} if {@code e}'s entity-type id is in a train-passenger
     * namespace (see {@link #TRAIN_PASSENGER_NAMESPACES}), e.g. PlayerMob. Such
     * entities are spared by {@link #killEntitiesAhead} so their fall-off
     * recovery AI can run instead of being discarded on contact.
     */
    private static boolean isTrainPassenger(Entity e) {
        return isTrainPassengerId(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()));
    }

    /**
     * Pure, registry-free core of {@link #isTrainPassenger}: {@code true} iff
     * {@code id}'s namespace is a train-passenger namespace. Package-private and
     * {@code static} so it is unit-testable without a live {@link Entity} or a
     * bootstrapped registry.
     */
    static boolean isTrainPassengerId(ResourceLocation id) {
        return id != null && TRAIN_PASSENGER_NAMESPACES.contains(id.getNamespace());
    }
}

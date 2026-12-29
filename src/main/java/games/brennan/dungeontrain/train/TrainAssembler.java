package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.train.id.CarriageIds;
import games.brennan.dungeontrain.train.id.GroupRecord;
import games.brennan.dungeontrain.train.id.RebuildScope;
import games.brennan.dungeontrain.train.memorial.MemorialRooms;

import games.brennan.dungeontrain.editor.ConnectPass;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient;
import games.brennan.dungeontrain.portal.PortalCarriageSelection;
import games.brennan.dungeontrain.portal.PortalRegistry;
import games.brennan.dungeontrain.ship.ManagedShip;
import games.brennan.dungeontrain.ship.Shipyard;
import games.brennan.dungeontrain.ship.Shipyards;
import games.brennan.dungeontrain.ship.sable.ColliderBatch;
import games.brennan.dungeontrain.template.GateContext;
import games.brennan.dungeontrain.track.TrackGenerator;
import games.brennan.dungeontrain.track.TrackGeometry;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import games.brennan.dungeontrain.worldgen.SilentBlockOps;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Assembles a train as N independent Sable sub-levels — each holding a
 * {@code groupSize}-carriage <i>group</i> — all sharing a
 * {@link TrainTransformProvider#getTrainId() trainId}.
 *
 * <p>Each group is its own kinematic body, which eliminates the COM-drift jitter
 * we hit with the previous "one big sub-level for the whole train" model: an
 * append no longer moves an existing group's MassTracker / rotationPoint.
 * <b>Runtime block mutations still do</b> — an explosion, a player mining, a
 * portal mirror write — and those are corrected by
 * {@link games.brennan.dungeontrain.ship.sable.CarriagePivotPin}, not by this
 * layout. Trains are reassembled into logical groups via {@link Trains}.</p>
 *
 * <p>{@code groupSize} comes from the per-world
 * {@link CarriageGenerationConfig#groupSize() generation config} and is
 * captured per-train at spawn time. Runtime config changes only affect
 * future {@code spawnTrain} calls — existing groups keep their groupSize.</p>
 *
 * <p>All ship-physics interaction goes through the {@link Shipyard} port,
 * so a future swap to a different physics mod only changes the
 * {@code ship.sable.*} adapter package.</p>
 */
public final class TrainAssembler {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * A relay build chosen for a shared slot, plus whether it was authored by someone in this world
     * (which the on-enter chat line reads). Null in the caller means "place a fresh template".
     */
    private record SharedPick(SharedCarriageClient.PoolLease lease, boolean authoredHere) {}

    /**
     * Decide what fills a shared-carriage slot: a relay build by anyone, a relay build by a player in
     * this world, or nothing (→ fresh local template). The bucket roll is deterministic per carriage
     * index (so a walk-back re-decides identically) — see {@link SharedCarriageRolls} — but whether a
     * bucket can actually be served depends on the async prefetch buffers.
     *
     * <p>A bucket that comes up empty falls through to the other lease bucket before giving up on a
     * fresh template: the alternative is leaving a community build sitting locked in a buffer while the
     * slot places an empty room. Only {@link SharedCarriageRolls.Bucket#FRESH} never falls through —
     * that share is what keeps blank canvases entering the pool at all.</p>
     */
    private static SharedPick tryLeaseShared(ServerLevel level, CarriageVariant variant, int carriagePIdx,
                                             CarriageDims dims, CarriageGenerationConfig genCfg,
                                             String stageId, List<String> onlineUuids) {
        if (!SharedCarriageFlags.isSharedVariant(variant.id())) return null;
        // canLease, not canDiscover: uploads stay on while the pool is not being served into runs.
        // Logged rather than returned silently — "the train has no community carriages" was
        // indistinguishable from a broken relay until logLeaseOutcome existed. Placed after the
        // shared-variant test for the same reason the portal check below is: the line then fires at
        // the frequency of shared slots (~1 in 73) rather than on every carriage in the world.
        if (!games.brennan.dungeontrain.event.SharedCarriageGate.canLease()) {
            logLeaseOutcome(carriagePIdx, "LEASING_OFF", null);
            return null;
        }
        if (!games.brennan.dungeontrain.event.SharedCarriageGate.canDriftNow()) {
            logLeaseOutcome(carriagePIdx, "DRIFT_LOCKED", null);
            return null;
        }
        // No part of a portal can be served from the pool. The variant rolled for this slot is an
        // ordinary one even here — the portal substitution happens later, inside CarriagePlacer.placeAt
        // — so without this check a buffered lease is stamped verbatim over the slot and the corridor
        // never gets placed at all, which is how an entry or exit intermittently came out as somebody
        // else's carriage. A corridor also has to match its twin block-for-block for the crossing to
        // work, and the cart between the two corridors is sealed space nobody can reach.
        //
        // Checked after the shared-variant test rather than before it so the log line stays at the
        // frequency of shared slots (~1 in 73) instead of firing on every portal index.
        if (PortalCarriageSelection.isPortalPart(level, carriagePIdx)) {
            logLeaseOutcome(carriagePIdx, "PORTAL_SLOT", null);
            return null;
        }
        // A slot no stage covers can't be matched against the pool at all — the relay only serves
        // carriages pooled under a stage, so this is a template slot by definition.
        if (stageId == null || stageId.isEmpty()) {
            logLeaseOutcome(carriagePIdx, "NO_STAGE", null);
            return null;
        }
        SharedCarriagePool.noteStageDemand(stageId); // steer the prefetch tick at the stage we're spawning into
        SharedCarriageRolls.Bucket bucket = SharedCarriageRolls.bucket(
                genCfg.seed(), carriagePIdx,
                games.brennan.dungeontrain.config.DungeonTrainConfig.getSharedCarriagePoolChance(),
                games.brennan.dungeontrain.config.DungeonTrainConfig.getSharedCarriageOwnChance());
        if (bucket == SharedCarriageRolls.Bucket.FRESH) {
            logLeaseOutcome(carriagePIdx, "ROLLED_FRESH", null);
            return null;
        }
        boolean ownFirst = bucket == SharedCarriageRolls.Bucket.OWN;
        SharedPick pick = ownFirst
                ? firstNonNull(() -> pollOwn(level, dims, stageId, onlineUuids, carriagePIdx),
                               () -> pollAny(level, dims, stageId, onlineUuids, carriagePIdx))
                : firstNonNull(() -> pollAny(level, dims, stageId, onlineUuids, carriagePIdx),
                               () -> pollOwn(level, dims, stageId, onlineUuids, carriagePIdx));
        if (pick != null) return pick;
        // Nothing buffered either way → fresh template. The spawn path never blocks on HTTP: a lease
        // that isn't already buffered isn't worth hitching the server thread for.
        logLeaseOutcome(carriagePIdx, SharedCarriagePool.isBackedOff() ? "BACKOFF_SUPPRESSED" : "BUFFER_EMPTY", null);
        return null;
    }

    /** Take a buffered build by anyone; flagged as the player's own if the relay says they authored it. */
    private static SharedPick pollAny(ServerLevel level, CarriageDims dims, String stageId,
                                      List<String> onlineUuids, int carriagePIdx) {
        SharedCarriageClient.PoolLease l = SharedCarriagePool.poll(dims, stageId,
                games.brennan.dungeontrain.event.SharedCarriageEvents.shownIds(level));
        if (l == null) return null;
        boolean own = l.owner() != null && !l.owner().isEmpty() && onlineUuids.contains(l.owner());
        markUsed(level, l);
        logLeaseOutcome(carriagePIdx, own ? "POOL_HIT_OWN" : "POOL_HIT", l);
        return new SharedPick(l, own);
    }

    /** Take a buffered build authored by one of the players currently in this world. */
    private static SharedPick pollOwn(ServerLevel level, CarriageDims dims, String stageId,
                                      List<String> onlineUuids, int carriagePIdx) {
        SharedCarriageClient.PoolLease l = SharedCarriagePool.pollOwn(dims, stageId, onlineUuids,
                games.brennan.dungeontrain.event.SharedCarriageEvents.shownIds(level));
        if (l == null) return null;
        markUsed(level, l);
        logLeaseOutcome(carriagePIdx, "OWN_HIT", l);
        return new SharedPick(l, true);
    }

    /**
     * Remember that this world has placed this build, so the relay is told not to offer it again. Done
     * at the poll, not at placement: a lease we fail to stamp is handed back to the pool for someone
     * else, but showing it here twice would still read as a repeat.
     */
    private static void markUsed(ServerLevel level, SharedCarriageClient.PoolLease lease) {
        try {
            DungeonTrainWorldData.get(level).markCarriageUsed(lease.id());
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] could not record used carriage id={}: {}", lease.id(), t.toString());
        }
    }

    private static SharedPick firstNonNull(java.util.function.Supplier<SharedPick> a,
                                           java.util.function.Supplier<SharedPick> b) {
        SharedPick first = a.get();
        return first != null ? first : b.get();
    }

    /** Uuids (dashless, as the relay stores them) of the players currently in this level. */
    private static List<String> onlinePlayerUuids(ServerLevel level) {
        List<String> out = new java.util.ArrayList<>();
        for (net.minecraft.server.level.ServerPlayer p : level.players()) {
            out.add(p.getUUID().toString().replace("-", ""));
        }
        return out;
    }

    /**
     * Record why a shared slot did or didn't get a relay carriage. Without this the distinct reasons
     * {@link #tryLeaseShared} returns null are indistinguishable in a log, and "the train has no
     * community carriages" can't be told apart from "the relay was never asked".
     */
    private static void logLeaseOutcome(int carriagePIdx, String outcome, SharedCarriageClient.PoolLease lease) {
        // INFO, not debug: at debug these lines are absent from every shipped log, which is precisely why
        // "no player has ever seen a shared carriage" took a code audit rather than a log read to diagnose.
        // A shared slot is ~1 in 73 carriages, so the volume is negligible.
        LOGGER.info("[DungeonTrain] shared slot pIdx={} → {}{} (buffered={})",
                carriagePIdx, outcome, lease == null ? "" : " id=" + lease.id(), SharedCarriagePool.buffered());
    }

    /**
     * Stamp a leased carriage's relay snapshot at {@code carriageOrigin} (world coords, pre-assembly).
     * The relay hands back a base blob PLUS an opaque delta log; we fold the deltas (those with
     * {@code seq > baseSeq}, in seq order) onto the base before placing. Returns the placed block
     * positions, or null on decode/dims/place failure (caller falls back to NEW).
     */
    /**
     * What a leased carriage put into the world: its placed blocks (for Sable's assemble) and the build's
     * captured entities, which are NOT spawned here — they wait for the group to settle, exactly like a
     * local carriage's contents entities ({@link PendingRelayEntitySpawn}).
     */
    /** A stamped lease: its blocks, its entities, and the coal its engine holds after this world's burn. */
    private record RelayPlacement(Set<BlockPos> blocks, net.minecraft.nbt.ListTag ents, int fuel) {}

    /** {@code group=<id>} or {@code rooms=[a,-,b]} for the spawn log — what a re-spawn must reproduce. */
    private static String summariseWhole(WholeGroupSelection.GroupPick groupPick,
                                         WholeCarriageSelection.RoomPick[] roomBySlot) {
        if (groupPick != null) return "group=" + groupPick.group().id();
        StringBuilder sb = new StringBuilder("rooms=[");
        for (int i = 0; i < roomBySlot.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(roomBySlot[i] == null ? "-" : roomBySlot[i].room().id());
        }
        return sb.append(']').toString();
    }

    /**
     * Hand each leased build's entities to its registry instance until the deferred spawn fires, so an
     * upload in the meantime carries them rather than the empty carriage (see
     * {@link SharedCarriageRegistry.Instance#holdRelayEnts}). Resolved by footprint, so a build spanning
     * the whole group is found from its first carriage's origin just as a one-carriage build is.
     */
    private static void holdPendingRelayEnts(UUID subLevelId, PendingRelayEntitySpawn[] pending) {
        for (PendingRelayEntitySpawn p : pending) {
            if (p == null) continue;
            BlockPos o = p.shipyardOrigin();
            SharedCarriageRegistry.Instance inst = SharedCarriageRegistry.resolve(subLevelId, o.getX(), o.getY(), o.getZ());
            if (inst != null) inst.holdRelayEnts(p.ents());
        }
    }

    private static RelayPlacement placeRelayLease(ServerLevel level, BlockPos carriageOrigin,
                                                  SharedCarriageClient.PoolLease lease, CarriageDims dims) {
        try {
            net.minecraft.nbt.CompoundTag snap = LeaseSnapshots.fold(lease);
            if (!LeaseSnapshots.matchesDims(snap, dims.length(), dims.height(), dims.width())) {
                LOGGER.warn("[DungeonTrain] leased carriage id={} dims mismatch — falling back to fresh.", lease.id());
                return null;
            }
            // Joining this world costs the build one coal, burnt in the snapshot so the engine lands holding it.
            games.brennan.dungeontrain.train.engine.EngineLease.Fuelled fuelled =
                    games.brennan.dungeontrain.train.engine.EngineLease.burnOnArrival(lease, snap);
            snap = fuelled.snap();
            int cellCount = snap.getList("cells", net.minecraft.nbt.Tag.TAG_COMPOUND).size();
            Set<BlockPos> placed = CarriageBlockSnapshot.place(level, carriageOrigin, snap);
            net.minecraft.nbt.ListTag ents = snap.getList("ents", net.minecraft.nbt.Tag.TAG_COMPOUND);
            LOGGER.debug("[DungeonTrain] relay carriage id={} at {}: {} cells → {} blocks in world ({} entities, baseSeq={} deltas={})",
                    lease.id(), carriageOrigin, cellCount, placed == null ? "FAILED" : placed.size(),
                    ents.size(), lease.baseSeq(), lease.deltas() == null ? 0 : lease.deltas().size());
            return placed == null ? null : new RelayPlacement(placed, ents, fuelled.coal());
        } catch (RelayBlobTooLargeException e) {
            return null;                               // LeaseSnapshots.fold has already said so, once
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Failed to place leased carriage id={}: {}", lease.id(), e.toString());
            return null;
        }
    }

    /** Register a leased Group carriage so later edits save back to the relay — one instance over the box. */
    private static void registerLeasedGroup(ServerLevel level, UUID subLevelId, UUID trainId, int anchorPIdx,
                                            BlockPos shipyardOrigin, CarriageDims box, CarriageVariant shell,
                                            String stageId, SharedGroupDrift.Pick pick, int fuel) {
        SharedCarriageClient.PoolLease lease = pick.lease();
        SharedCarriageRegistry.Instance inst = SharedCarriageRegistry.register(
            level, subLevelId, trainId, anchorPIdx, shipyardOrigin, box, shell.id(), true,
            pick.authoredHere(), lease.owner(), lease.id(), lease.token(), LeaseSnapshots.seqSeed(lease),
            stageId, lease.credits(), lease.deaths(), SharedCarriageClient.PoolLease.KIND_CARRIAGE_GROUP);
        inst.setNameId(games.brennan.dungeontrain.train.id.BuildNameIds.forLease(lease, level, anchorPIdx));
        inst.visits().seed(lease.visits());
        reportArrival(inst, fuel);
    }

    /**
     * A leased build has joined this world and burnt a coal. The relay hears the new count straight
     * away rather than at the next idle heartbeat, so a world that closes in the next minute still
     * paid for its visit. The same heartbeat carries the name id, which a build stored before name ids
     * takes from here.
     */
    private static void reportArrival(SharedCarriageRegistry.Instance inst, int fuel) {
        inst.setFuel(fuel);
        inst.stampContact(System.currentTimeMillis());
        games.brennan.dungeontrain.event.SharedUploadFlow.heartbeat(inst);
    }

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    private TrainAssembler() {}

    /**
     * Spawn a fresh train consisting of enough groups to cover the
     * requested {@code count} carriages, snapped outward to group
     * boundaries. Deletes any previously-loaded Dungeon Train sub-levels
     * first so the world starts with exactly this one new train.
     *
     * @return the lead group's {@link ManagedShip} — useful for callers
     *     that want a representative handle (the bootstrap log,
     *     {@code /dt spawn} output, etc.). The full train is reachable
     *     via {@link Trains#findById(ServerLevel, UUID)}.
     */
    public static ManagedShip spawnTrain(ServerLevel level, BlockPos origin, Vector3dc velocity, int count, Vector3dc spawnerWorldPos, CarriageDims dims) {
        return spawnTrain(level, origin, velocity, count, spawnerWorldPos, dims, 0);
    }

    /**
     * {@link #spawnTrain(ServerLevel, BlockPos, Vector3dc, int, Vector3dc, CarriageDims)} with the
     * carriage numbering started at {@code pIdxBase} instead of 0: the carriage at {@code origin}
     * is numbered {@code pIdxBase} (rounded down to its group), and the train is laid out exactly
     * where it would be with base 0. A run woken from a nap passes the bed carriage's number, so
     * everything that reads a carriage number as depth sees the run's real depth.
     */
    public static ManagedShip spawnTrain(ServerLevel level, BlockPos origin, Vector3dc velocity, int count, Vector3dc spawnerWorldPos, CarriageDims dims, int pIdxBase) {
        int deleted = deleteExistingTrains(level);
        if (deleted > 0) {
            LOGGER.info("[DungeonTrain] Deleted {} existing carriage(s) before spawn", deleted);
        }
        return spawnCore(level, origin, velocity, count, spawnerWorldPos, dims, pIdxBase);
    }

    /**
     * Spawn an additional train without deleting any existing trains in
     * {@code level}. Each invocation creates a new {@link UUID} trainId;
     * carriages from this call do NOT join any pre-existing train.
     *
     * <p>Used by {@code /dt debug pair} to place two independent trains
     * side by side. The legacy {@code globalPIdxBase} parameter is
     * preserved for ABI compatibility but ignored.</p>
     */
    @SuppressWarnings("unused")
    public static ManagedShip spawnSuccessor(ServerLevel level, BlockPos origin, Vector3dc velocity, int count, Vector3dc spawnerWorldPos, CarriageDims dims, int legacyGlobalPIdxBase) {
        return spawnCore(level, origin, velocity, count, spawnerWorldPos, dims, 0);
    }

    private static ManagedShip spawnCore(ServerLevel level, BlockPos origin, Vector3dc velocity, int count, Vector3dc spawnerWorldPos, CarriageDims dims, int pIdxBase) {
        if (count <= 0) {
            throw new IllegalArgumentException("Cannot spawn a train with count <= 0 (got " + count + ")");
        }

        // At spawn time, worldToShip is undefined for sub-levels that don't
        // exist yet, so initialPIdx is computed in plain world space. The
        // pIdx-to-world convention: origin.x is the world X of pIdx 0's
        // ENCLOSED CARRIAGE start (NOT the sub-level's back pad — the
        // back pad sits at origin.x − halfPadLen).
        int localPIdx = (int) Math.floor((spawnerWorldPos.x() - origin.getX()) / (double) dims.length());

        // Each Sable sub-level packs `groupSize` enclosed carriages PLUS
        // a half-flatbed pad on each side, sitting OUTSIDE the integer
        // carriage-slot grid:
        //
        //   [BACK pad | groupSize × enclosed | FRONT pad]
        //   ←halfPadLen→ ← groupSize × length → ←halfPadLen→
        //
        // Both pads use a SINGLE half-sized NBT derived once from
        // FLATBED — BACK stamps it as-is, FRONT stamps it mirrored
        // (Mirror.FRONT_BACK). Adjacent groups' BACK + FRONT pads at
        // every seam combine to 2×halfPadLen blocks of contiguous floor.
        CarriageGenerationConfig genCfg = DungeonTrainWorldData.get(level).getGenerationConfig();
        int groupSize = genCfg.groupSize();
        int length = dims.length();
        int halfPadLen = CarriagePlacer.halfPadLen(dims);
        int subLevelStride = groupSize * length + 2 * halfPadLen;

        // Bootstrap spawns ONLY the seed group — the one containing the
        // player's initial pIdx. {@link TrainCarriageAppender} extends
        // the train backward and forward over the next several ticks
        // (capped at one new group per tick) until it covers the
        // player's window of `count` carriages.
        //
        // Why not bulk-spawn all `count` carriages here:
        // {@code Shipyards.assemble} returns a {@link ManagedShip} whose
        // backing Sable {@code ServerSubLevel} is queued for asynchronous
        // plot-loading. A burst spawn of N sub-levels in one tick races
        // against Sable's lazy load: the appender on subsequent ticks
        // sees only a subset of just-created sub-levels in
        // {@code SubLevelContainer.getAllSubLevels()} and was previously
        // tricked into stacking duplicates at the same anchor. Spawning
        // one per tick gives Sable's plot-loader a full tick to register
        // each new sub-level before the next is requested.
        // Geometry is laid out from the LOCAL index (origin.x = local pIdx 0), so the base never moves
        // the train; only its numbering shifts, by whole groups so slots keep their place in a group.
        SeedNumbering seed = seedNumbering(localPIdx, pIdxBase, groupSize);
        int initialPIdx = seed.initialPIdx();
        int seedAnchor = seed.seedAnchor();
        int seedGroupOriginX = origin.getX() + seed.localGroupIdx() * subLevelStride - halfPadLen;
        BlockPos seedGroupOrigin = new BlockPos(seedGroupOriginX, origin.getY(), origin.getZ());

        UUID trainId = UUID.randomUUID();

        TrackGeometry geometry = new TrackGeometry(
            origin.getY() - 2,
            origin.getY() - 1,
            origin.getZ(),
            origin.getZ() + dims.width() - 1);

        LOGGER.info("[DungeonTrain] Spawning train trainId={} seedAnchor={} (initialPIdx={}, targetCount={}) groupSize={} halfPadLen={} subLevelStride={} dims={}x{}x{} velocity={} origin={} — appender will extend",
            trainId, seedAnchor, initialPIdx, count, groupSize, halfPadLen, subLevelStride,
            length, dims.height(), dims.width(),
            velocity, origin);

        ManagedShip seedShip = spawnGroup(level, seedGroupOrigin, velocity, seedAnchor, groupSize, dims, trainId);
        TrainCarriageAppender.holdSpawnedSeed(level, trainId, seedShip);
        if (seedShip.getKinematicDriver() instanceof TrainTransformProvider seedProvider) {
            recordPlotReadoutOffset(level, seedProvider, seedGroupOrigin);
            seedProvider.setTrackGeometry(geometry);
            TrackGenerator.bootstrapPendingChunks(level, seedShip, seedProvider);
        }

        return seedShip;
    }

    /** The seed group's numbering: {@code initialPIdx}/{@code seedAnchor} numbered, {@code localGroupIdx} for placement. */
    record SeedNumbering(int initialPIdx, int seedAnchor, int localGroupIdx) {}

    /**
     * Number the seed group. {@code localPIdx} is the spawner's carriage counted from the origin;
     * {@code pIdxBase} is added after rounding it down to a whole group, so a group's anchor stays a
     * multiple of {@code groupSize} and base 0 gives exactly the old numbering.
     */
    static SeedNumbering seedNumbering(int localPIdx, int pIdxBase, int groupSize) {
        int g = Math.max(1, groupSize);
        int localAnchor = Math.floorDiv(localPIdx, g) * g;
        int shift = Math.floorDiv(pIdxBase, g) * g;
        return new SeedNumbering(localPIdx + shift, localAnchor + shift, Math.floorDiv(localAnchor, g));
    }

    /**
     * Remembers how far the seed group's Sable plot sits from its real X and Z right now, as the train
     * spawns. Readouts of a targeted carriage block take this off, so they read near where the train
     * started ({@code client/CoordinateDisguise#targetedBlock}). Display only: nothing reads it back on
     * the server, so a fault here is logged and the spawn carries on.
     */
    private static void recordPlotReadoutOffset(ServerLevel level, TrainTransformProvider provider, BlockPos worldOrigin) {
        try {
            BlockPos plot = provider.getShipyardOrigin();
            if (plot == null) return;
            long dx = (long) plot.getX() - worldOrigin.getX();
            long dz = (long) plot.getZ() - worldOrigin.getZ();
            DungeonTrainWorldData.get(level.getServer().overworld()).setPlotReadoutOffset(dx, dz);
            LOGGER.info("[DungeonTrain] Plot readout offset at train spawn: dx={} dz={}", dx, dz);
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Could not record the plot readout offset at train spawn", e);
        }
    }

    /**
     * Assemble a single GROUP of {@code groupSize} enclosed carriages,
     * wrapped on each end by a half-flatbed pad (when groupSize > 1),
     * into one Sable sub-level. Used both by {@link #spawnTrain}'s
     * initial loop and by {@link TrainCarriageAppender} when a player
     * advances past the train's current pIdx range.
     *
     * <p>Sub-level world layout (groupSize > 1):
     * <pre>
     *   [BACK pad | enclosed₀ | enclosed₁ | … | enclosed_{n-1} | FRONT pad]
     *   ←halfPadLen→ ← groupSize × dims.length() blocks → ←halfPadLen→
     * </pre>
     * Sub-level total span: {@code groupSize × length + 2 × halfPadLen}
     * blocks (37 for length=9, groupSize=3). Both pads use the same
     * half-sized NBT extracted from FLATBED — BACK stamps as-is, FRONT
     * stamps with {@link Mirror#FRONT_BACK}.</p>
     *
     * <p>Variant selection for enclosed slots is per-carriage via
     * {@link CarriagePlacer#enclosedVariantForIndex(int, CarriageGenerationConfig)},
     * deterministic on absolute pIdx — never produces a flatbed-like
     * variant (the pads already provide bed continuity at every seam).</p>
     *
     * <p>Edge case: when {@code groupSize == 1} (e.g. {@code /dt debug pair}
     * probe), the sub-level holds a single enclosed carriage at
     * {@code origin} with NO pads — pads only make sense when there
     * are enclosed carriages to flank.</p>
     *
     * @param origin       sub-level's world-space minimum corner. For
     *                     groupSize > 1: the BACK pad's lowest-X corner
     *                     (= anchor enclosed carriage's lowest-X minus
     *                     halfPadLen). For groupSize == 1: the lone
     *                     enclosed carriage's lowest-X corner.
     * @param anchorPIdx   absolute pIdx of the LOWEST enclosed carriage
     *                     in this group
     * @param groupSize    number of enclosed carriages (≥ 1)
     * @param trainId      UUID shared by every group in the same train
     */
    public static ManagedShip spawnGroup(ServerLevel level, BlockPos origin, Vector3dc velocity, int anchorPIdx, int groupSize, CarriageDims dims, UUID trainId) {
        // Guard the whole place -> assemble -> contents sequence rather than just the stamp, so the
        // window is one contiguous span with no gap between passes for a cascade to land in. What it
        // protects is the pre-lift work in the SOURCE world, at ordinary coordinates the mixin's
        // shipyard test can't see; once blocks are at shipyard coords the position test takes over.
        // See CarriageStampGuard.
        // ColliderBatch: the same span is one Sable collider batch — the stamp, the lift into the
        // plot, the airing of the source cells and the contents pass each hit Sable's per-block voxel
        // update, ~3–4× the group's block count; the batch defers them and re-uploads each touched
        // chunk section once on exit. Nothing ticks inside this call, and the template's entities are
        // spawned ticks later by the settle tracker, so nothing can stand on the pending collider.
        // ConnectPass lift capture: On / Off fence cells forced during the pre-lift placement are
        // re-homed to shipyard coordinates once the group is lifted (committed inside), so their
        // arms hold for the carriage's life. The finally drops a capture a failed lift left open.
        ConnectPass.beginLiftCapture();
        try {
            long[] stampDone = new long[2];
            return CarriageStampGuard.call(() -> {
                ManagedShip ship = ColliderBatch.call(() -> {
                    ManagedShip built = spawnGroupGuarded(level, origin, velocity, anchorPIdx, groupSize, dims, trainId);
                    stampDone[0] = System.nanoTime();
                    stampDone[1] = AppenderPhases.cpuNow();
                    return built;
                });
                // The collider batch's one rebuild of every touched section runs as the scope closes.
                if (stampDone[0] != 0L) {
                    AppenderPhases.add(AppenderPhases.Phase.COLLIDER, stampDone[0]);
                    AppenderPhases.addCpu(AppenderPhases.Phase.COLLIDER, stampDone[1]);
                }
                return ship;
            });
        } finally {
            ConnectPass.endLiftCapture();
        }
    }

    /** The blocks the last {@link #rebuildGroup} stood up; server-thread only, like the placement. */
    private static Set<BlockPos> rebuiltBlocks = Set.of();
    /** The running rebuild's stand-in for the lift's shape pass; see {@link #rebuildGroup}. */
    private static Runnable rebuildSettle = () -> {};

    /**
     * Stand group {@code anchorPIdx} up again as ordinary world blocks at {@code origin}, through the
     * same code the train builds it with. The caller opens the {@link RebuildScope} and the
     * {@link games.brennan.dungeontrain.template.TestGate} carrying the recorded context; this does the
     * placing, and returns every block it wrote.
     *
     * @param origin  where the back pad's lowest corner goes (the enclosed run starts a half pad after it
     *                when the group has more than one carriage)
     * @param settle  run where the train lifts the group: after the shells and pads, before the locked
     *                fence / wall / pane arms are put back and before the contents go in, which the
     *                train lays after the lift and so never re-shapes
     */
    public static Set<BlockPos> rebuildGroup(ServerLevel level, BlockPos origin, int anchorPIdx, int groupSize,
                                             CarriageDims dims, Runnable settle) {
        if (!RebuildScope.active()) throw new IllegalStateException("rebuildGroup needs a RebuildScope");
        rebuiltBlocks = Set.of();
        ConnectPass.beginLiftCapture();
        try {
            rebuildSettle = settle;
            CarriageStampGuard.call(() -> spawnGroupGuarded(level, origin, null, anchorPIdx, groupSize, dims, UUID.randomUUID()));
        } finally {
            rebuildSettle = () -> {};
            ConnectPass.endLiftCapture();
        }
        Set<BlockPos> out = rebuiltBlocks;
        rebuiltBlocks = Set.of();
        return out;
    }

    /**
     * The group's {@link CarriageLayout}: the session's forced Group cadence when one is set (a
     * testing aid — {@link FullCarriageSettings#force}), else the seeded draw on the layout weights.
     */
    /** The {@code carriages}-long box at {@code origin} where first-find extras may go. */
    private static games.brennan.dungeontrain.trainperks.FirstAppleBoost.Box appleBox(BlockPos origin, CarriageDims dims,
                                                                               int carriages, int pIdx) {
        return new games.brennan.dungeontrain.trainperks.FirstAppleBoost.Box(
            net.minecraft.world.level.levelgen.structure.BoundingBox.fromCorners(
                origin, origin.offset(dims.length() * carriages - 1, dims.height(), dims.width())), pIdx,
            dims.length());
    }

    /** One cosmic apple into a container of the {@code carriages}-long box at {@code origin}. */
    private static boolean placeApple(ServerLevel level, BlockPos origin, CarriageDims dims, int carriages,
                                    CarriageGenerationConfig genCfg, int pIdx) {
        net.minecraft.world.level.levelgen.structure.BoundingBox box = net.minecraft.world.level.levelgen.structure.BoundingBox.fromCorners(
            origin, origin.offset(dims.length() * carriages - 1, dims.height(), dims.width()));
        return games.brennan.dungeontrain.trainperks.CosmicAppleDrops.place(level, box, genCfg.seed(), pIdx);
    }

    private static CarriageLayout layoutFor(ServerLevel level, int anchorPIdx, int groupSize, long seed) {
        if (FullCarriageSettings.forced() > 0) {
            return FullCarriageSelection.isFullGroup(level, anchorPIdx, groupSize, seed)
                ? CarriageLayout.GROUP : CarriageLayout.ROOMS;
        }
        long groupIndex = Math.floorDiv((long) anchorPIdx, Math.max(1, groupSize));
        return CarriageLayout.draw(seed, groupIndex, LayoutWeights.current());
    }

    private static ManagedShip spawnGroupGuarded(ServerLevel level, BlockPos origin, Vector3dc velocity, int anchorPIdx, int groupSize, CarriageDims dims, UUID trainId) {
        if (groupSize < 1) {
            throw new IllegalArgumentException("groupSize must be ≥ 1, got " + groupSize);
        }

        long tStart = System.nanoTime();
        long cStart = AppenderPhases.cpuNow();
        long cPhase = cStart;
        int length = dims.length();
        int halfPadLen = CarriagePlacer.halfPadLen(dims);
        boolean wrapWithPads = groupSize > 1;
        int subLevelLength = wrapWithPads ? (groupSize * length + 2 * halfPadLen) : length;
        int enclosedStartOffset = wrapWithPads ? halfPadLen : 0;

        // The group's first enclosed carriage's ACTUAL world-X. `origin` is the real placement
        // corner (the seed uses the formula; the appender uses the live-relative placed position),
        // so this is the same world-X frame the band terrain / track gate on — feeding it to the
        // shell / contents / parts dimension gate makes the whole group's stage flip in lockstep
        // with the band beneath it, instead of trailing it by the appender's accumulated MIN_GAP /
        // collision drift (worst at the End and on leaving the Nether). See GateContext.forCarriageAtWorldX.
        // Pin the gate X to whatever this anchor FIRST resolved at. An anchor can be spawned fresh
        // more than once — cleanupGhostAnchors deletes + unregisters anchors past the visible edge and
        // the appender re-spawns them — and by then the train has travelled, so a live re-sample lands
        // in a different band and rebuilds the group as a different stage and a different carriage
        // (the "one carriage at render distance loads from a different stage" report). Placement below
        // still uses the live `origin`; only the gate input is stable. See Trains.gateWorldXOrRecord.
        int placedAnchorWorldX = origin.getX() + enclosedStartOffset;
        // A rebuild gates on the recorded context (TestGate scope), not a world-X, and must not pin
        // one into the real train's map.
        int groupAnchorWorldX = RebuildScope.active()
            ? placedAnchorWorldX : Trains.gateWorldXOrRecord(trainId, anchorPIdx, placedAnchorWorldX);

        int cleared = clearSubLevelVolume(level, origin, subLevelLength, dims);
        long tAfterClear = AppenderPhases.add(AppenderPhases.Phase.CLEAR, tStart);
        cPhase = AppenderPhases.addCpu(AppenderPhases.Phase.CLEAR, cPhase);
        if (cleared > 0) {
            LOGGER.debug("[DungeonTrain] Cleared {} world blocks in sub-level footprint anchorPIdx={} groupSize={} subLevelLength={} at {}",
                cleared, anchorPIdx, groupSize, subLevelLength, origin);
        }

        CarriageGenerationConfig genCfg = DungeonTrainWorldData.get(level).getGenerationConfig();
        // Asked here, once: the contents may go in next tick and the mobs much later (EnemyContentsGate).
        final boolean withoutEnemies = EnemyContentsGate.withoutEnemies(
            level, trainId, anchorPIdx, groupSize, origin.getX(), subLevelLength);

        // Attribute any lease this group takes to the host player. SharedCarriageEvents' prefetch tick
        // also caches this, but the world-load spawn runs before that tick has fired — leases taken here
        // would otherwise reach the relay with an empty holder, so the admin view can't say who has a
        // carriage locked.
        if (!level.players().isEmpty() && !RebuildScope.active()) {
            net.minecraft.server.level.ServerPlayer host = level.players().get(0);
            // The display name is extra personal data, so it needs the contribution consent gate; the uuid
            // keeps its existing looser terms. No consent → uuid only, and our edits stay uncredited.
            String hostName = games.brennan.dungeontrain.event.SharedCarriageGate.canContribute(host)
                    ? host.getGameProfile().getName() : "";
            SharedCarriagePool.setHost(host.getUUID().toString().replace("-", ""), hostName);
        }

        // Place every enclosed carriage in the group at world coords.
        // For groupSize > 1, the enclosed run starts at
        // origin + halfPadLen; pad placement runs separately afterwards.
        // For groupSize == 1, the lone enclosed carriage sits at origin
        // and there are no pads.
        Set<BlockPos> blocks = new HashSet<>();

        // Transition flatbeds: slots claimed for a dimension/band transition stand as the full built-in
        // flatbed (open deck) whatever the rolls say. Claims ahead of the lead rider are made here, timed
        // to the train speed and their pace; respawns read the recorded claim. See TransitionFlatbeds.
        // A rebuild replays the claims its id recorded: live claims follow the riders.
        final RebuildScope rebuild = RebuildScope.current();
        final boolean[] transitionFlatbed = rebuild != null
            ? rebuild.transitionSlots(groupSize)
            : TransitionFlatbeds.forcedSlots(level, trainId, anchorPIdx, groupSize,
                velocity == null ? 0.0 : velocity.x(),
                subLevelLength + TrainCarriageAppender.TARGET_GAP_BLOCKS);
        final boolean anyTransitionFlatbed = transitionFlatbed != null;
        // The whole group stands as the group-sized flatbed; only a world that can't build it falls back
        // to single flatbed carriages in a run of rooms.
        final FullCarriageSelection.FullPick transitionGroup = anyTransitionFlatbed
            ? FullCarriageSelection.pickShell(level, TransitionFlatbeds.GROUP_SHELL, anchorPIdx, groupSize, dims) : null;
        final boolean singleTransitionFlatbeds = anyTransitionFlatbed && transitionGroup == null;

        CarriageVariant[] enclosedBySlot = new CarriageVariant[groupSize];
        // Per-slot worldgen stage: gates which pooled carriages this slot may draw, and stamps a fresh
        // build's origin so it is only ever placed back into the same stage.
        String[] stageBySlot = new String[groupSize];
        // Non-null for slots filled from the relay pool (leased build placed verbatim); null = fresh/local.
        SharedPick[] pickBySlot = new SharedPick[groupSize];
        // Each leased slot's captured entities, carried from placement to the deferred spawn below.
        net.minecraft.nbt.ListTag[] relayEntsBySlot = new net.minecraft.nbt.ListTag[groupSize];
        int[] relayFuelBySlot = new int[groupSize];
        // Whose builds count as "own" for this group — resolved once, since it can't change mid-spawn.
        List<String> onlineUuids = onlinePlayerUuids(level);
        // Whole-room slots and the whole-group verdict — see WholeCarriageSelection / WholeGroupSelection.
        WholeCarriageSelection.RoomPick[] roomBySlot = new WholeCarriageSelection.RoomPick[groupSize];
        GateContext anchorGate = GateContext.forCarriageAtWorldX(level, groupAnchorWorldX, anchorPIdx, length);
        // How the group is filled: rooms, a Half pair or one Group carriage, drawn by the layout
        // weights. A layout whose pool has nothing for this group falls back to rooms.
        // A group holding a transition flatbed is the group flatbed (or, failing that, rooms) — never a
        // drawn Group / Whole / Half run.
        CarriageLayout layout = transitionGroup != null ? CarriageLayout.GROUP
            : anyTransitionFlatbed ? CarriageLayout.ROOMS : layoutFor(level, anchorPIdx, groupSize, genCfg.seed());
        // A Group carriage: one group-long shell over the run, its Group contents laid after assembly
        // like any carriage's. Portal groups never take one — see FullCarriageSelection.
        FullCarriageSelection.FullPick drawnFull = transitionGroup != null ? transitionGroup
            : layout == CarriageLayout.GROUP ? FullCarriageSelection.pick(level, anchorPIdx, groupSize, dims, genCfg.seed(), anchorGate) : null;
        // Drawing the Whole Group template makes the run a whole group, the way drawing `whole`
        // makes a slot a whole room; with none that fits, the template stands as the Group carriage.
        WholeGroupSelection.GroupPick groupPick = !anyTransitionFlatbed
            && WholeGroupSelection.wantsWholeGroup(level, anchorPIdx, groupSize, drawnFull == null ? null : drawnFull.shell())
                ? WholeGroupSelection.pick(level, anchorPIdx, groupSize, dims, genCfg.seed(), anchorGate) : null;
        final boolean wholeGroup = groupPick != null;
        if (wholeGroup) {
            // One template over the whole run, stamped at the first enclosed slot's shell anchor and
            // resolved in the anchor's stage — one build, one stage, as the editor authored it.
            BlockPos runOrigin = origin.offset(enclosedStartOffset, 0, 0);
            String anchorStage = games.brennan.dungeontrain.template.StageResolver.stageIdFor(anchorGate);
            blocks.addAll(StagePlacementScope.with(anchorStage, games.brennan.dungeontrain.block.flag.FlagRoll.scopeKey(level, anchorPIdx),
                () -> WholeGroupSelection.place(level, runOrigin, groupPick, dims, groupSize, genCfg.seed(), anchorPIdx)));
        }
        final FullCarriageSelection.FullPick fullPick = wholeGroup ? null : drawnFull;
        final boolean fullGroup = fullPick != null;
        // A drifting Group carriage: the whole group-long box travels the relay as one build. It either
        // stamps another world's copy across the run, or stands as this Group carriage and uploads the
        // first time someone changes it. See SharedGroupDrift.
        final String fullStage = fullGroup
            ? games.brennan.dungeontrain.template.StageResolver.stageIdFor(anchorGate) : null;
        final CarriageDims groupBox = fullGroup
            ? ContentsSize.FULL.shellDims(dims, groupSize).orElse(null) : null;
        // A rebuild never leases: the relay pool has moved on, so it stands the carriage generated here.
        final boolean groupDrifts = groupBox != null && transitionGroup == null && rebuild == null
            && SharedGroupDrift.drifts(anchorPIdx, groupSize, genCfg.seed(), fullStage,
                games.brennan.dungeontrain.trainperks.DriftChance.bestRank(level));
        SharedGroupDrift.Pick groupLease = null;
        net.minecraft.nbt.ListTag groupLeaseEnts = null;
        int groupLeaseFuelValue = -1;
        if (fullGroup) {
            BlockPos runOrigin = origin.offset(enclosedStartOffset, 0, 0);
            if (groupDrifts) {
                SharedGroupDrift.Pick pick = SharedGroupDrift.lease(
                    level, anchorPIdx, groupBox, fullStage, genCfg.seed(), onlineUuids);
                if (pick != null) {
                    // Stamped verbatim like a slot's lease, under the anchor's stage so a placeholder
                    // block the author's world uploaded never reaches a live train.
                    RelayPlacement placement = StagePlacementScope.with(fullStage, games.brennan.dungeontrain.block.flag.FlagRoll.scopeKey(level, anchorPIdx),
                        () -> placeRelayLease(level, runOrigin, pick.lease(), groupBox));
                    if (placement == null) {
                        SharedGroupPool.returnLease(pick.lease()); // failed → the Group carriage stands instead
                    } else {
                        blocks.addAll(placement.blocks());
                        groupLease = pick;
                        groupLeaseEnts = placement.ents();
                        groupLeaseFuelValue = placement.fuel();
                    }
                }
                if (groupLease == null) SharedGroupDrift.logFresh(anchorPIdx);
            }
            if (groupLease == null) {
                blocks.addAll(StagePlacementScope.with(fullStage, games.brennan.dungeontrain.block.flag.FlagRoll.scopeKey(level, anchorPIdx),
                    () -> FullCarriageSelection.place(level, runOrigin, fullPick, dims, groupSize, genCfg.seed(), anchorPIdx)));
            }
        }
        final SharedGroupDrift.Pick groupLeasePick = groupLease;
        final int groupLeaseFuel = groupLeaseFuelValue;
        // A Half pair: two Half shells end to end, each its own pick — see HalfCarriageSelection.
        HalfCarriageSelection.HalfPick halfPick = layout == CarriageLayout.HALVES && !wholeGroup
            ? HalfCarriageSelection.pick(level, anchorPIdx, groupSize, dims, genCfg.seed(), anchorGate) : null;
        final boolean halfGroup = halfPick != null;
        if (halfGroup) {
            BlockPos runOrigin = origin.offset(enclosedStartOffset, 0, 0);
            String anchorStage = games.brennan.dungeontrain.template.StageResolver.stageIdFor(anchorGate);
            blocks.addAll(StagePlacementScope.with(anchorStage, games.brennan.dungeontrain.block.flag.FlagRoll.scopeKey(level, anchorPIdx),
                () -> HalfCarriageSelection.place(level, runOrigin, halfPick, dims, groupSize, genCfg.seed(), anchorPIdx)));
        }

        java.util.function.LongPredicate portalGroups =
            games.brennan.dungeontrain.portal.PortalCarriageSelection.portalGroups(level, genCfg.groupSize());
        for (int slot = 0; slot < groupSize; slot++) {
            int carriagePIdx = anchorPIdx + slot;
            BlockPos carriageOrigin = origin.offset(enclosedStartOffset + slot * length, 0, 0);
            // Gate the shell pick by this carriage's Diff-Level + worldgen phase. Phase comes from
            // the group's ACTUAL placed world-X so it matches the contents / parts / track gates and
            // the band terrain (Diff-Level still derives from pIdx — see GateContext.forCarriageAtWorldX).
            GateContext gateCtx = GateContext.forCarriageAtWorldX(level, groupAnchorWorldX, carriagePIdx, length);
            boolean forcedFlatbed = singleTransitionFlatbeds && transitionFlatbed[slot];
            CarriageVariant variant = forcedFlatbed
                ? CarriagePlacer.flatbedVariant()
                : CarriagePlacer.enclosedVariantForIndex(carriagePIdx, genCfg, gateCtx, portalGroups);
            enclosedBySlot[slot] = variant;
            String stageId = games.brennan.dungeontrain.template.StageResolver.stageIdFor(gateCtx);
            stageBySlot[slot] = stageId;
            if (wholeGroup) {
                // The run is already standing; this slot's shell, lease and room passes are all skipped.
                PortalRegistry.get(level).noteStamped(carriagePIdx, false);
                PlacedCarriageFacts.recordWholeGroup(carriagePIdx, variant, groupPick.group().id());
                continue;
            }
            if (fullGroup) {
                // Likewise: the Full shell spans every slot. The anchor slot's contents are recorded
                // when they are laid after assembly; the rest are the same carriage.
                PortalRegistry.get(level).noteStamped(carriagePIdx, false);
                enclosedBySlot[slot] = fullPick.shell();
                if (groupLeasePick != null) PlacedCarriageFacts.recordRelayBuild(carriagePIdx, fullPick.shell());
                else if (slot > 0) PlacedCarriageFacts.recordShellOnly(carriagePIdx, fullPick.shell());
                continue;
            }
            if (halfGroup) {
                // The two halves span every slot; their contents are laid after assembly from the
                // first and last slots, one per half. The slot between is inside them.
                PortalRegistry.get(level).noteStamped(carriagePIdx, false);
                CarriageVariant half = slot * length < halfPick.secondOffset()
                    ? halfPick.first().shell() : halfPick.second().shell();
                enclosedBySlot[slot] = half;
                if (slot > 0 && slot < groupSize - 1) PlacedCarriageFacts.recordShellOnly(carriagePIdx, half);
                continue;
            }

            // Within a spawnGroup call, the enclosed run is wrapped by
            // half-flatbed pads when groupSize > 1. Slot 0's BACK door
            // and slot N-1's FRONT door therefore face flatbed-like
            // geometry; inner slots face other enclosed carriages.
            // For groupSize == 1, the lone carriage has no pads (per
            // wrapWithPads above) — its neighbours come from whatever
            // sits adjacent in the world, which the placer doesn't
            // currently know about, so both flags stay false.
            // A transition flatbed inside the run is the same open edge for the carriage beside it.
            boolean flatbedAtBack  = (wrapWithPads && slot == 0)
                || (singleTransitionFlatbeds && slot > 0 && transitionFlatbed[slot - 1]);
            boolean flatbedAtFront = (wrapWithPads && slot == groupSize - 1)
                || (singleTransitionFlatbeds && slot < groupSize - 1 && transitionFlatbed[slot + 1]);

            // Shared-carriage RELAY path: if this shared slot draws a build (the community pool, or one
            // authored by a player here) AND a lease is buffered, stamp it VERBATIM (no parts/variants/
            // contents/loot overlays — blocks come from the relay). The one exception is stage
            // placeholder blocks: the upload carries them as authored, so this slot's stage is held
            // in scope for the stamp exactly as CarriagePlacer.placeAt does — a placeholder must
            // never reach a live train. Otherwise fall through to normal placement (the FRESH path).
            Set<BlockPos> carriageBlocks = null;
            SharedPick pick = forcedFlatbed || rebuild != null
                ? null : tryLeaseShared(level, variant, carriagePIdx, dims, genCfg, stageId, onlineUuids);
            if (pick != null) {
                SharedCarriageClient.PoolLease lease = pick.lease();
                RelayPlacement placement = StagePlacementScope.with(stageId, games.brennan.dungeontrain.block.flag.FlagRoll.scopeKey(level, carriagePIdx),
                        () -> placeRelayLease(level, carriageOrigin, lease, dims));
                if (placement == null) {               // decode/dims/place failure → hand the lease back
                    SharedCarriagePool.returnLease(lease);
                } else {
                    carriageBlocks = placement.blocks();
                    relayEntsBySlot[slot] = placement.ents();
                    relayFuelBySlot[slot] = placement.fuel();
                    pickBySlot[slot] = pick;
                    // This slot now holds somebody else's build, and this path never reaches
                    // CarriagePlacer.placeAt — so the record has to be cleared here or nowhere. The
                    // guard in tryLeaseShared reads the LIVE portal verdict, which moves with game
                    // mode; a slot recorded as a corridor and then leased over would keep a swap
                    // plane standing above a shared carriage. See PortalStampRecord.
                    PortalRegistry.get(level).noteStamped(carriagePIdx, false);
                    // Stamped verbatim — no contents pick happens for this slot, so the debug
                    // panel is told that rather than being left to guess.
                    PlacedCarriageFacts.recordRelayBuild(carriagePIdx, variant);
                }
            }
            // Whole-room path: the shell roll landed on `whole`, so draw a room from the pool and stamp
            // it verbatim (no parts/variants/contents overlays), under this slot's stage like a lease.
            // Nothing fitting → carriageBlocks stays null and `whole.nbt` places as a plain carriage.
            if (carriageBlocks == null && !forcedFlatbed) {
                WholeCarriageSelection.RoomPick room = WholeCarriageSelection.pickRoom(
                    level, variant, carriagePIdx, dims, genCfg.seed(), gateCtx);
                if (room != null) {
                    carriageBlocks = StagePlacementScope.with(stageId, games.brennan.dungeontrain.block.flag.FlagRoll.scopeKey(level, carriagePIdx),
                        () -> WholeCarriageSelection.place(level, carriageOrigin, room, dims, genCfg.seed(), carriagePIdx));
                    roomBySlot[slot] = room;
                    PortalRegistry.get(level).noteStamped(carriagePIdx, false);
                    PlacedCarriageFacts.recordWholeRoom(carriagePIdx, variant, room.room().id());
                }
            }
            if (carriageBlocks == null) {
                // applyContents=false: defer until after assembly so entities
                // land in shipyard space, not world space.
                carriageBlocks = CarriagePlacer.placeAt(
                    level, carriageOrigin, variant, dims, genCfg, carriagePIdx,
                    false, flatbedAtBack, flatbedAtFront, groupAnchorWorldX);
            }
            if (carriageBlocks.isEmpty()) {
                LOGGER.warn("[DungeonTrain] spawnGroup produced empty enclosed block set anchorPIdx={} slot={} carriagePIdx={} variant={} at {}",
                    anchorPIdx, slot, carriagePIdx, variant.id(), carriageOrigin);
            }
            blocks.addAll(carriageBlocks);
        }

        // Place the half-flatbed pads at sub-level boundaries. Each pad is stamped for the stage of
        // the carriage it abuts, so the flatbed template's stage placeholder blocks resolve to that
        // stage's real blocks — this call runs outside CarriagePlacer.placeAt, so the scope has to
        // be entered here (the same seam the relay lease needs above).
        // Both pads of this group are cut from one flatbed — the built-in, or a flatbed variant drawn
        // by weight for the group (FlatbedPadSelection).
        CarriageVariant padFlatbed = wrapWithPads
            ? FlatbedPadSelection.pick(anchorPIdx, groupSize, genCfg.seed(), anchorGate) : null;
        if (wrapWithPads) {
            BlockPos backPadOrigin = origin;
            // A SHORT Half pair's run ends early; the front pad follows it in, so the group is shorter.
            int shortening = halfGroup ? halfPick.shortening() : 0;
            BlockPos frontPadOrigin = origin.offset(halfPadLen + groupSize * length - shortening, 0, 0);
            StagePlacementScope.run(stageBySlot[0], () -> blocks.addAll(CarriagePlacer.placeHalfFlatbedPad(
                level, backPadOrigin, CarriagePlacer.HalfPadSide.BACK, dims, padFlatbed)));
            StagePlacementScope.run(stageBySlot[groupSize - 1], () -> blocks.addAll(CarriagePlacer.placeHalfFlatbedPad(
                level, frontPadOrigin, CarriagePlacer.HalfPadSide.FRONT, dims, padFlatbed)));
        }
        long tAfterPlace = AppenderPhases.add(AppenderPhases.Phase.PLACE, tAfterClear);
        long cBeforePlace = cPhase;
        cPhase = AppenderPhases.addCpu(AppenderPhases.Phase.PLACE, cPhase);
        long cpuPlace = cPhase - cBeforePlace;

        // What this group was built with, for its carriages' ids. Recorded here, where the gate and
        // every verdict are known, because nothing later can work them out again (see GroupRecord).
        CarriageIds.record(level, anchorPIdx, CarriageIds.recordOf(anchorGate, groupSize,
            PortalCarriageSelection.isPortalGroup(level, anchorPIdx), transitionFlatbed,
            FullCarriageSettings.forced() > 0 || WholeGroupSettings.forced() > 0,
            sharedBuildsBySlot(pickBySlot, groupLeasePick, groupSize)));

        if (rebuild != null) {
            // A rebuild stands as world blocks: no Sable ship. In the lift's place, its shape pass and the
            // re-lock of locked cells; then the contents and entities the train defers until a group
            // settles go straight in.
            rebuildSettle.run();
            ConnectPass.commitLiftCapture(level, origin, origin);
            furnishRebuild(level, origin, dims, genCfg, anchorPIdx, groupSize, enclosedStartOffset,
                groupAnchorWorldX, enclosedBySlot, roomBySlot, groupPick, fullPick, halfPick);
            LOGGER.info("[DungeonTrain] Rebuilt group anchorPIdx={} groupSize={} enclosed=[{}] stages=[{}] whole={} at {}",
                anchorPIdx, groupSize, summariseVariants(enclosedBySlot), summariseStages(stageBySlot),
                summariseWhole(groupPick, roomBySlot), origin);
            rebuiltBlocks = blocks;
            return null;
        }

        ManagedShip ship = Shipyards.of(level).assemble(blocks, 1.0);
        long tAfterAssemble = AppenderPhases.add(AppenderPhases.Phase.ASSEMBLE, tAfterPlace);
        long cBeforeAssemble = cPhase;
        cPhase = AppenderPhases.addCpu(AppenderPhases.Phase.ASSEMBLE, cPhase);
        long cpuAssemble = cPhase - cBeforeAssemble;

        // Resolve the sub-level's shipyard origin = the back pad's
        // lowest-X corner in shipyard coords (or, for groupSize == 1,
        // the anchor carriage's lowest-X corner — same thing since
        // origin == anchor in that case). Contents placement and the
        // appender's pIdx-from-player calc both shift by enclosedStartOffset.
        Vector3d shipyardOriginVec = new Vector3d(origin.getX(), origin.getY(), origin.getZ());
        ship.worldToShip(shipyardOriginVec);
        BlockPos shipyardOrigin = new BlockPos(
            (int) Math.round(shipyardOriginVec.x),
            (int) Math.round(shipyardOriginVec.y),
            (int) Math.round(shipyardOriginVec.z));
        ConnectPass.commitLiftCapture(level, origin, shipyardOrigin);

        // Contents pass at shipyard coords for each enclosed carriage.
        // We split the contents into two phases to dodge the entity-displacement
        // bug: blocks now, entities deferred until placement settles.
        //   • Blocks travel with the ship via shipyard chunks regardless of
        //     any {@code shiftSpawnPosition} the placement tracker applies
        //     during collision resolution, so it's safe to stamp them now.
        //   • Entities are added with {@code level.addFreshEntity} at the
        //     shipyard world position; VS's shipyard-entity mixin binds them
        //     to the ship lazily, and that lazy bind interacting with the
        //     per-tick shifts is the suspected cause of entities going
        //     missing in newly-spawned carriages. Deferred to
        //     {@code TrainCarriageAppender.runPlacementCollisionTracker} after
        //     {@code CLEAN_TICKS_FOR_SUCCESS} consecutive collision-free ticks.
        PendingContentsEntitySpawn[] pendingEntities = new PendingContentsEntitySpawn[groupSize];
        PendingRelayEntitySpawn[] pendingRelayEntities = new PendingRelayEntitySpawn[groupSize];
        PendingWholeDecorSpawn[] pendingWholeDecor = new PendingWholeDecorSpawn[groupSize];
        // Cosmic apples: about one group in five, and at least one per Diff-Level (Level 0 too), in the drawn slot's
        // containers (-1 = none here). A drawn slot with no free container (or no contents pass) hands the
        // apple on to the next carriage of the group that has one. None until someone has unlocked a perk
        // (CosmicAppleDrops.open), and none while nobody online has a rank left to spend one on (AppleNeed).
        int appleSlot = games.brennan.dungeontrain.trainperks.CosmicAppleDrops.open(level.getServer())
                && games.brennan.dungeontrain.trainperks.AppleNeed.needed(level.getServer())
            ? games.brennan.dungeontrain.trainperks.CosmicAppleDrops.slotFor(genCfg.seed(), anchorPIdx, groupSize) : -1;
        // First apple (FirstAppleBoost): while nobody on the server has taken one, the group is topped up to
        // two apples, in the unshared boxes that ran a contents pass, after the loop.
        games.brennan.dungeontrain.trainperks.FirstAppleBoost.Owed firstAppleOwed =
            games.brennan.dungeontrain.trainperks.FirstAppleBoost.owed(level.getServer());
        boolean firstAppleSeeking = firstAppleOwed != games.brennan.dungeontrain.trainperks.FirstAppleBoost.Owed.NONE;
        // The unshared boxes that ran a contents pass: where a pot apple or a first-find extra may go after the loop.
        final net.minecraft.nbt.ListTag groupLeaseEntsHeld = groupLeaseEnts;
        // The contents pass, as one unit: it runs here, or on the next tick when no player is near the
        // group (PendingContentsFill). Everything it reads is fixed by now.
        final Runnable contents = () -> {
            boolean appleOwed = appleSlot >= 0;
            java.util.List<games.brennan.dungeontrain.trainperks.FirstAppleBoost.Box> appleBoxes = new java.util.ArrayList<>();
            for (int slot = 0; slot < groupSize; slot++) {
                int carriagePIdx = anchorPIdx + slot;
                BlockPos carriageShipyardOrigin = shipyardOrigin.offset(enclosedStartOffset + slot * length, 0, 0);
                CarriageVariant variant = enclosedBySlot[slot];
                SharedPick pick = pickBySlot[slot];
                if (pick != null) {
                    // RELAY carriage: its blocks were stamped verbatim from the relay snapshot. Do NOT run the
                    // contents/loot pass — contents come from the relay, and so do the ENTITIES: the build's
                    // own armor stands, item frames and mobs are stashed for the deferred spawn (this world
                    // generates nothing for a leased slot; it puts back what the author left).
                    // Register it as leased so later edits save back to the relay.
                    SharedCarriageClient.PoolLease lease = pick.lease();
                    pendingEntities[slot] = null;
                    net.minecraft.nbt.ListTag relayEnts = relayEntsBySlot[slot];
                    if (relayEnts != null && !relayEnts.isEmpty()) {
                        pendingRelayEntities[slot] =
                                new PendingRelayEntitySpawn(carriageShipyardOrigin, relayEnts, carriagePIdx);
                    }
                    SharedCarriageRegistry.Instance inst = SharedCarriageRegistry.register(
                        level, ship.subLevelId(), trainId, carriagePIdx,
                        carriageShipyardOrigin, dims, variant.id(), true, pick.authoredHere(), lease.owner(),
                        lease.id(), lease.token(),
                        LeaseSnapshots.seqSeed(lease), // seq floor = max(baseSeq, delta seqs) so our edits clear the relay watermark
                        stageBySlot[slot], lease.credits(), lease.deaths());
                    inst.setNameId(games.brennan.dungeontrain.train.id.BuildNameIds.forLease(lease, level, carriagePIdx));
                    inst.visits().seed(lease.visits());
                    reportArrival(inst, relayFuelBySlot[slot]);
                    continue;
                }
                if (fullGroup) {
                    // One carriage over the run: its contents and its entities go in once, from the
                    // anchor slot, into the Full box; the shell's own decor goes back like a whole
                    // group's. The other slots are inside the same carriage and have nothing of their own.
                    pendingEntities[slot] = null;
                    if (slot == 0 && groupLeasePick != null) {
                        // A leased Group carriage: its blocks and entities are the build as its world left it,
                        // so nothing is generated. Registered once, at the first carriage, over the whole box.
                        registerLeasedGroup(level, ship.subLevelId(), trainId, carriagePIdx, carriageShipyardOrigin,
                            groupBox, fullPick.shell(), fullStage, groupLeasePick, groupLeaseFuel);
                        if (groupLeaseEntsHeld != null && !groupLeaseEntsHeld.isEmpty()) {
                            pendingRelayEntities[slot] = new PendingRelayEntitySpawn(
                                carriageShipyardOrigin, groupLeaseEntsHeld, carriagePIdx, length, groupSize);
                        }
                        continue;
                    }
                    if (slot == 0) {
                        CarriagePlacer.applyContentsBlocksAt(level, carriageShipyardOrigin, fullPick.shell(), dims,
                            genCfg, carriagePIdx, groupAnchorWorldX, withoutEnemies);
                        if (appleOwed) appleOwed = !placeApple(level, carriageShipyardOrigin, dims, groupSize, genCfg, anchorPIdx);
                        if (!groupDrifts) {
                            appleBoxes.add(appleBox(carriageShipyardOrigin, dims, groupSize, anchorPIdx));
                        }
                        pendingEntities[slot] = new PendingContentsEntitySpawn(
                            carriageShipyardOrigin, fullPick.shell(), dims, genCfg, carriagePIdx, groupAnchorWorldX, withoutEnemies);
                        pendingWholeDecor[slot] = new PendingWholeDecorSpawn(
                            carriageShipyardOrigin, fullPick.template(), carriagePIdx, groupSize);
                        if (groupDrifts) {
                            // A fresh drifting Group carriage: uploads whole the first time someone changes it.
                            // Registered AFTER the contents pass, as a fresh shared slot is — registered before
                            // it, every contents block would count as an edit and upload an untouched build.
                            int coal = games.brennan.dungeontrain.train.engine.EngineStamp.ensure(level,
                                carriageShipyardOrigin, groupBox, games.brennan.dungeontrain.train.engine.DriftEngine.FRESH_COAL);
                            SharedCarriageRegistry.Instance fresh = SharedCarriageRegistry.register(level, ship.subLevelId(), trainId, carriagePIdx,
                                carriageShipyardOrigin, groupBox, fullPick.shell().id(), false, false, "", null, null, 0,
                                fullStage, SharedCarriageClient.Credits.EMPTY, SharedCarriageClient.Deaths.EMPTY,
                                SharedCarriageClient.PoolLease.KIND_CARRIAGE_GROUP);
                            fresh.setFuel(coal);
                            fresh.setNameId(games.brennan.dungeontrain.train.id.BuildNameIds.forCarriage(level, carriagePIdx));
                        } else if (groupBox != null && transitionGroup == null
                                && games.brennan.dungeontrain.event.SharedCarriageGate.canDiscover()
                                && fullStage != null && !fullStage.isEmpty()) {
                            // Not drifting, but could be: an engine set down anywhere in it makes all of it drift.
                            games.brennan.dungeontrain.train.engine.EngineConversion.rememberGroup(
                                carriagePIdx, groupSize, groupBox, fullStage, fullPick.shell().id());
                        }
                    }
                    continue;
                }
                if (halfGroup) {
                    // Each half is its own carriage box: the first from slot 0, the second from the last
                    // slot at its own origin. Contents, entities and the shell's decor go in per half.
                    pendingEntities[slot] = null;
                    int halfOffset = slot == 0 ? 0 : slot == groupSize - 1 ? halfPick.secondOffset() : -1;
                    if (halfOffset >= 0) {
                        BlockPos halfShipyardOrigin = shipyardOrigin.offset(enclosedStartOffset + halfOffset, 0, 0);
                        HalfCarriageSelection.Half half = slot == 0 ? halfPick.first() : halfPick.second();
                        // Both halves' lock groups roll at the pair's key (the second half's is remapped).
                        try (games.brennan.dungeontrain.editor.LockRollKey.Scope pair =
                                 HalfCarriageSelection.pairScope(genCfg.seed(), anchorPIdx, groupSize)) {
                            CarriagePlacer.applyContentsBlocksAt(level, halfShipyardOrigin, half.shell(), dims,
                                genCfg, carriagePIdx, groupAnchorWorldX, withoutEnemies);
                        }
                        // The drawn half first; a first half with no free container hands it to the second.
                        boolean firstHalf = appleSlot < (groupSize + 1) / 2;
                        int halfLength = slot == 0 ? halfPick.secondOffset() : groupSize * length - halfPick.secondOffset();
                        {
                            appleBoxes.add(appleBox(halfShipyardOrigin,
                                new CarriageDims(halfLength, dims.width(), dims.height()), 1, carriagePIdx));
                        }
                        if (appleOwed && (slot != 0 || firstHalf)) {
                            appleOwed = !placeApple(level, halfShipyardOrigin, new CarriageDims(halfLength, dims.width(), dims.height()),
                                1, genCfg, anchorPIdx);
                        }
                        pendingEntities[slot] = new PendingContentsEntitySpawn(
                            halfShipyardOrigin, half.shell(), dims, genCfg, carriagePIdx, groupAnchorWorldX, anchorPIdx, withoutEnemies);
                        pendingWholeDecor[slot] = new PendingWholeDecorSpawn(
                            halfShipyardOrigin, half.template(), carriagePIdx, 1);
                    }
                    continue;
                }
                if (wholeGroup || roomBySlot[slot] != null) {
                    // Stamped verbatim from the Whole pool — no contents pass and nothing generated, but
                    // the template's OWN entities still have to go back: the armor stands, pictures,
                    // minecarts and mobs its author saved with it. Deferred like both siblings above,
                    // because the blocks here are lifted into the sub-level the same tick and a stamp-time
                    // entity is left standing on the track. See PendingWholeDecorSpawn.
                    pendingEntities[slot] = null;
                    if (wholeGroup) {
                        // One record for the run, on the anchor slot: a group's template spans every
                        // carriage, and spawning it once per slot would put the whole group's decor in
                        // each of them. The per-carriage tagging happens inside spawnWholeDecorAt.
                        if (slot == 0) {
                            pendingWholeDecor[slot] = new PendingWholeDecorSpawn(
                                carriageShipyardOrigin, groupPick.template(), carriagePIdx, groupSize);
                        }
                    } else {
                        pendingWholeDecor[slot] = new PendingWholeDecorSpawn(
                            carriageShipyardOrigin, roomBySlot[slot].template(), carriagePIdx, 1);
                    }
                    continue;
                }
                MemorialRooms.whileBuilding(trainId, () -> CarriagePlacer.applyContentsBlocksAt(
                    level, carriageShipyardOrigin, variant, dims, genCfg, carriagePIdx, groupAnchorWorldX, withoutEnemies));
                boolean memorial = MemorialRooms.isAt(level, carriageShipyardOrigin);
                if (appleOwed && !memorial && slot >= appleSlot) appleOwed = !placeApple(level, carriageShipyardOrigin, dims, 1, genCfg, carriagePIdx);
                // Stash for the appender's tick handler to fire once the
                // placement-collision tracker confirms this group has settled.
                // FLATBEDs (variant.type == FLATBED) have null entries — the
                // appender skips null slots. Per-slot stashing (rather than one
                // record for the group) keeps the model trivially correct if
                // groupSize ever moves to mixed-variant groups.
                pendingEntities[slot] = new PendingContentsEntitySpawn(
                    carriageShipyardOrigin, variant, dims, genCfg, carriagePIdx, groupAnchorWorldX, withoutEnemies);
                // One player's memorial never drifts, and its barrel holds their flowers and nothing else.
                if (memorial) continue;
                // Fresh shared carriage (NEW path): register it so a real edit later queues a delta and
                // uploads the build to the pool for the first time. seqSeed=0 (a brand-new relay row is baseSeq=0).
                // The stage precondition mirrors tryLeaseShared's: the relay pools a carriage under its stage
                // and refuses to lease one that has none, so registering a stageless slot would upload a build
                // nobody can ever be served — pool pollution, and the author's work silently stranded.
                // The portal exclusion mirrors tryLeaseShared's: what stands in a portal slot is a corridor
                // (or the sealed cart between two of them), not this slot's rolled variant, so registering
                // it would upload a corridor to the community pool the first time anyone edited one.
                // An ordinary carriage whose template carries a Drifting Engine Block drifts too: the engine is what
                // makes a carriage drift. Every fresh drifting carriage gets one, empty (FRESH_COAL), set down
                // before registering so it is not mistaken for somebody's edit.
                boolean registeredShared = false;
                if (games.brennan.dungeontrain.event.SharedCarriageGate.canDiscover()
                        && games.brennan.dungeontrain.event.SharedCarriageGate.canDriftNow()
                        && !PortalCarriageSelection.isPortalPart(level, carriagePIdx)
                        && stageBySlot[slot] != null && !stageBySlot[slot].isEmpty()
                        && (SharedCarriageFlags.isSharedVariant(variant.id())
                            || games.brennan.dungeontrain.train.engine.EngineStamp.find(level, carriageShipyardOrigin,
                                games.brennan.dungeontrain.train.engine.EngineStamp.size(dims)) != null)) {
                    int coal = games.brennan.dungeontrain.train.engine.EngineStamp.ensure(level, carriageShipyardOrigin,
                            dims, games.brennan.dungeontrain.train.engine.DriftEngine.FRESH_COAL);
                    // No credits and no deaths: nobody has contributed to — or died in — a brand-new local
                    // build yet.
                    SharedCarriageRegistry.Instance fresh = SharedCarriageRegistry.register(level, ship.subLevelId(),
                            trainId, carriagePIdx, carriageShipyardOrigin, dims, variant.id(), false, false, "", null, null, 0,
                            stageBySlot[slot], SharedCarriageClient.Credits.EMPTY,
                            SharedCarriageClient.Deaths.EMPTY);
                    fresh.setFuel(coal);
                    fresh.setNameId(games.brennan.dungeontrain.train.id.BuildNameIds.forCarriage(level, carriagePIdx));
                    registeredShared = true;
                } else if (games.brennan.dungeontrain.event.SharedCarriageGate.canDiscover()
                        && !PortalCarriageSelection.isPortalPart(level, carriagePIdx)
                        && stageBySlot[slot] != null && !stageBySlot[slot].isEmpty()
                        && !(variant instanceof CarriageVariant.Builtin b && b.type() == CarriagePlacer.CarriageType.FLATBED)) {
                    // Not drifting, but could be: setting a Drifting Engine Block down in it later makes it drift.
                    games.brennan.dungeontrain.train.engine.EngineConversion.remember(
                            carriagePIdx, stageBySlot[slot], variant.id());
                }
                if (!registeredShared) {
                    // Not shared: a pot apple or a first-find extra may go here (and come out again) without uploading anything.
                    appleBoxes.add(appleBox(carriageShipyardOrigin, dims, 1, carriagePIdx));
                }
            }
            if (appleOwed && !appleBoxes.isEmpty()) {
                // No chest took it by the group's last carriage: an empty decorated pot may.
                appleOwed = !games.brennan.dungeontrain.trainperks.CosmicAppleDrops.placeInPot(level,
                    appleBoxes.stream().map(games.brennan.dungeontrain.trainperks.FirstAppleBoost.Box::box).toList(),
                    genCfg.seed(), anchorPIdx);
            }
            if (firstAppleSeeking) {
                games.brennan.dungeontrain.trainperks.FirstAppleBoost.placeExtras(level, appleBoxes,
                    appleSlot >= 0 && !appleOwed, groupSize,
                    firstAppleOwed == games.brennan.dungeontrain.trainperks.FirstAppleBoost.Owed.MARKERS);
            }
        };
        final boolean holdFill = PendingContentsFill.mayHold(level, origin, subLevelLength);
        long tAfterContents = tAfterAssemble;
        long cpuContents = 0L;
        if (!holdFill) {
            contents.run();
            tAfterContents = AppenderPhases.add(AppenderPhases.Phase.CONTENTS, tAfterAssemble);
            cpuContents = AppenderPhases.addCpu(AppenderPhases.Phase.CONTENTS, cPhase) - cPhase;
        }

        TrainTransformProvider provider = new TrainTransformProvider(
            velocity, shipyardOrigin, level.dimension(), anchorPIdx, groupSize, dims, trainId);
        // What the contents pass leaves for the settle tracker; handed over once the pass has run.
        final Runnable attachPending = () -> {
            provider.setPendingContentsEntitySpawns(pendingEntities);
            provider.setPendingRelayEntitySpawns(pendingRelayEntities);
            holdPendingRelayEnts(ship.subLevelId(), pendingRelayEntities);
            provider.setPendingWholeDecorSpawns(pendingWholeDecor);
        };
        if (!holdFill) attachPending.run();
        ship.setKinematicDriver(provider);
        ship.setStatic(true);

        // Pre-seed spawnGameTick at the ACTUAL spawn moment, not when Sable
        // first calls nextTransform (which can lag many ticks for far-from-
        // player carriages and leaves them permanently behind by
        // velocity * lateTicks blocks — see
        // {@link TrainTransformProvider#preSeedSpawnTick} for the full
        // explanation). NOTE: we deliberately do NOT pre-seed spawnWorldPos
        // — Sable's pose translation uses the block-AABB centre (see
        // {@code SableShipyard.computeAnchor}), not the back-pad corner —
        // so spawnWorldPos must come from {@code input.currentPosition()}
        // on first kinematic tick to stay in Sable's coordinate frame.
        provider.preSeedSpawnTick(level.getGameTime());

        // Register in the spawn-time truth source. Sable's SubLevelContainer
        // is lazy after assembly (a freshly-assembled sub-level can take
        // several ticks to appear in getAllSubLevels()), so the appender
        // can't trust Trains.byTrainId for "what anchors does this train
        // already own." The registry is the authoritative answer.
        Trains.registerSpawned(trainId, anchorPIdx, ship);
        // Template-baked chest contents were never rolled: fingerprint them as placed, so a difficulty
        // swap leaves them alone until someone touches them.
        if (!holdFill) games.brennan.dungeontrain.event.DifficultyWorldLootEvents.fingerprintCarriage(level, ship);

        long tEnd = System.nanoTime();
        // stages=[...] and gateX are the only in-log view of the worldgen stage this group resolved.
        // A second spawn of the same anchorPIdx must show the SAME stages and the SAME enclosed
        // variants as the first — that equality is what Trains.gateWorldXOrRecord buys, and how the
        // "different stage at render distance" regression would announce itself again.
        // fill=next-tick: the contents pass is held (contents=0 here); its own "Filled group" line follows.
        LOGGER.info("[DungeonTrain] Spawned group anchorPIdx={} groupSize={} enclosed=[{}] stages=[{}] whole={} gateX={} placedX={} pads={} trainId={} ship id={} shipyardOrigin={} blocks={} timing(ms): clear={} place={} assemble={} contents={} total={} cpu(ms): place={} assemble={} contents={} total={} fill={}",
            anchorPIdx, groupSize, summariseVariants(enclosedBySlot),
            summariseStages(stageBySlot), summariseWhole(groupPick, roomBySlot), groupAnchorWorldX, placedAnchorWorldX,
            wrapWithPads ? "back+front" : "none",
            trainId, ship.id(), shipyardOrigin, blocks.size(),
            (tAfterClear - tStart) / 1_000_000,
            (tAfterPlace - tAfterClear) / 1_000_000,
            (tAfterAssemble - tAfterPlace) / 1_000_000,
            (tAfterContents - tAfterAssemble) / 1_000_000,
            (tEnd - tStart) / 1_000_000,
            cpuPlace / 1_000_000, cpuAssemble / 1_000_000, cpuContents / 1_000_000,
            (AppenderPhases.cpuNow() - cStart) / 1_000_000,
            holdFill ? "next-tick" : "now");

        if (holdFill) {
            PendingContentsFill.hold(level, new PendingContentsFill.Job(anchorPIdx,
                () -> ship.isResident() && Trains.knownAnchors(trainId).contains(anchorPIdx),
                () -> {
                    long tFill = System.nanoTime();
                    long cFill = AppenderPhases.cpuNow();
                    contents.run();
                    attachPending.run();
                    games.brennan.dungeontrain.event.DifficultyWorldLootEvents.fingerprintCarriage(level, ship);
                    long tFilled = AppenderPhases.add(AppenderPhases.Phase.CONTENTS, tFill);
                    long cFilled = AppenderPhases.addCpu(AppenderPhases.Phase.CONTENTS, cFill);
                    LOGGER.info("[DungeonTrain] Filled group anchorPIdx={} ship id={} timing(ms): contents={} cpu(ms): contents={}",
                        anchorPIdx, ship.id(), (tFilled - tFill) / 1_000_000, (cFilled - cFill) / 1_000_000);
                },
                () -> {
                    // The fill would have registered these leases; with the group gone, hand them back.
                    for (SharedPick pick : pickBySlot) {
                        if (pick != null) SharedCarriagePool.returnLease(pick.lease());
                    }
                    if (groupLeasePick != null) SharedGroupPool.returnLease(groupLeasePick.lease());
                }));
        }

        return ship;
    }

    /** The relay build each slot was leased from, {@link GroupRecord#NOT_SHARED} where none was. */
    private static int[] sharedBuildsBySlot(SharedPick[] pickBySlot, SharedGroupDrift.Pick groupLease, int groupSize) {
        int[] shared = new int[groupSize];
        for (int slot = 0; slot < groupSize; slot++) {
            shared[slot] = groupLease != null ? groupLease.lease().id()
                : pickBySlot[slot] != null ? pickBySlot[slot].lease().id() : GroupRecord.NOT_SHARED;
        }
        return shared;
    }

    /**
     * The rebuild's version of the post-assembly contents pass: the same calls, at world coordinates,
     * with the entities and template decor the train defers to the settle tracker spawned at once —
     * nothing lifts a rebuilt group, so there is nothing to wait for.
     */
    private static void furnishRebuild(ServerLevel level, BlockPos origin, CarriageDims dims,
                                       CarriageGenerationConfig genCfg, int anchorPIdx, int groupSize,
                                       int enclosedStartOffset, int groupAnchorWorldX,
                                       CarriageVariant[] enclosedBySlot,
                                       WholeCarriageSelection.RoomPick[] roomBySlot,
                                       WholeGroupSelection.GroupPick groupPick,
                                       FullCarriageSelection.FullPick fullPick,
                                       HalfCarriageSelection.HalfPick halfPick) {
        int length = dims.length();
        BlockPos runOrigin = origin.offset(enclosedStartOffset, 0, 0);
        if (groupPick != null) {
            CarriagePlacer.spawnWholeDecorAt(level, runOrigin, groupPick.template(), anchorPIdx, groupSize, dims);
            return;
        }
        if (fullPick != null) {
            furnish(level, runOrigin, fullPick.shell(), dims, genCfg, anchorPIdx, groupAnchorWorldX);
            CarriagePlacer.spawnWholeDecorAt(level, runOrigin, fullPick.template(), anchorPIdx, groupSize, dims);
            return;
        }
        if (halfPick != null) {
            furnish(level, runOrigin, halfPick.first().shell(), dims, genCfg, anchorPIdx, groupAnchorWorldX);
            CarriagePlacer.spawnWholeDecorAt(level, runOrigin, halfPick.first().template(), anchorPIdx, 1, dims);
            int last = anchorPIdx + groupSize - 1;
            BlockPos secondOrigin = runOrigin.offset(halfPick.secondOffset(), 0, 0);
            try (games.brennan.dungeontrain.editor.LockRollKey.Scope pair =
                     HalfCarriageSelection.pairScope(genCfg.seed(), anchorPIdx, groupSize)) {
                furnish(level, secondOrigin, halfPick.second().shell(), dims, genCfg, last, groupAnchorWorldX);
            }
            CarriagePlacer.spawnWholeDecorAt(level, secondOrigin, halfPick.second().template(), last, 1, dims);
            return;
        }
        for (int slot = 0; slot < groupSize; slot++) {
            int carriagePIdx = anchorPIdx + slot;
            BlockPos carriageOrigin = runOrigin.offset(slot * length, 0, 0);
            if (roomBySlot[slot] != null) {
                CarriagePlacer.spawnWholeDecorAt(level, carriageOrigin, roomBySlot[slot].template(), carriagePIdx, 1, dims);
            } else {
                furnish(level, carriageOrigin, enclosedBySlot[slot], dims, genCfg, carriagePIdx, groupAnchorWorldX);
            }
        }
    }

    private static void furnish(ServerLevel level, BlockPos origin, CarriageVariant variant, CarriageDims dims,
                                CarriageGenerationConfig genCfg, int carriagePIdx, int groupAnchorWorldX) {
        final boolean withoutEnemies = false; // a rebuild stands at no place in a run
        CarriagePlacer.applyContentsBlocksAt(level, origin, variant, dims, genCfg, carriagePIdx, groupAnchorWorldX, withoutEnemies);
        CarriagePlacer.applyContentsEntitiesAt(level, origin, variant, dims, genCfg, carriagePIdx, groupAnchorWorldX, withoutEnemies);
    }

    /**
     * Comma-joined stage ids for the log line. {@code StageResolver.stageIdFor} returns null when no
     * stage covers a slot's level/phase (it warns separately), so nulls render as {@code -} rather
     * than blowing up the spawn on a logging call.
     */
    private static String summariseStages(String[] stages) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < stages.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(stages[i] == null ? "-" : stages[i]);
        }
        return sb.toString();
    }

    private static String summariseVariants(CarriageVariant[] variants) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < variants.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(variants[i].id());
        }
        return sb.toString();
    }

    /**
     * Return every loaded {@link TrainTransformProvider} group in
     * {@code level}, ungrouped. Drop-in usage for legacy callers
     * ({@code /dt speed}, settings screen) that iterate providers and
     * mutate them. Per-train operations should prefer
     * {@link Trains#byTrainId(ServerLevel)}.
     */
    public static List<TrainTransformProvider> getActiveTrainProviders(ServerLevel level) {
        List<TrainTransformProvider> providers = new ArrayList<>();
        for (ManagedShip ship : Shipyards.of(level).findAll()) {
            if (ship.getKinematicDriver() instanceof TrainTransformProvider p) {
                providers.add(p);
            }
        }
        return providers;
    }

    /**
     * Public deletion helper for callers that need a clean slate before
     * spawning their own carriages outside the {@link #spawnTrain} path —
     * e.g. {@code /dt debug pair}, which spawns single-carriage groups
     * directly via {@link #spawnGroup}. Returns the count of carriages
     * deleted.
     */
    public static int deleteAllTrains(ServerLevel level) {
        return deleteExistingTrains(level);
    }

    private static int deleteExistingTrains(ServerLevel level) {
        Set<UUID> surviving = trainsOutside(level);
        // Before the registry goes: it is the only list of what is asleep in Sable holding.
        Set<UUID> woken = wakeHeldGroups(level);
        if (surviving.isEmpty()) {
            forgetAllTrains();
        } else {
            forgetTrainsExcept(surviving, level);
        }
        games.brennan.dungeontrain.event.CarriageGroupGapTicker.resetWarnings();
        Shipyard shipyard = Shipyards.of(level);
        // Gather the doomed ships BEFORE touching force-loads, because the
        // shared-carriage handback below has to read their still-live plots.
        List<ManagedShip> trains = new ArrayList<>();
        for (ManagedShip ship : shipyard.findAll()) {
            if (ship.getKinematicDriver() instanceof TrainTransformProvider) {
                trains.add(ship);
            }
        }
        warnIfNotWoken(woken, trains);
        returnSharedCarriages(level, trains);
        // Sweep any trailing-segment force-load tickets before the train
        // re-fills. Guarantees no DT force-load survives a session boundary —
        // Sable persists tickets to disk and resurrects the ticketed
        // sub-levels on world load, so a ticket left live at save would
        // otherwise reappear as an orphan carriage. See SableShipyard.
        shipyard.releaseAllForceLoads();
        for (ManagedShip ship : trains) {
            shipyard.delete(ship);
        }
        CarriagePersistenceStore.clear(level);
        // Same reasoning, for the contents-despawn snapshots: a fresh train must never inherit mobs
        // swept from the previous one. This also covers the bootstrap path — every server start
        // rebuilds the train through here — which is what reclaims files a crash left behind.
        ContentsSnapshotStore.clear(level);
        return trains.size();
    }

    /**
     * Trains that run in any other dimension than {@code level}. Each dimension has its own train, but the
     * stores that describe trains are shared, so a wipe has to know whose entries to leave alone.
     */
    private static Set<UUID> trainsOutside(ServerLevel level) {
        Set<UUID> out = Trains.registeredOutside(level.dimension());
        for (ServerLevel other : level.getServer().getAllLevels()) {
            if (other == level) continue;
            for (TrainTransformProvider p : getActiveTrainProviders(other)) out.add(p.getTrainId());
        }
        return out;
    }

    /** No other dimension has a train: start from nothing. */
    private static void forgetAllTrains() {
        // Wipe the spawn-time registry first so any trainIds being torn
        // down here don't linger as ghost entries that would block a
        // future appender from re-spawning at those anchors. Also clear
        // the appender's wait-for-Sable-settle tracker so the first
        // post-wipe spawn doesn't get gated on a now-deleted ship's AABB.
        Trains.clearRegistry();
        // Anything wakeHeldGroups could not bring back would otherwise answer isHeld for the
        // freshly spawned train's re-used anchors.
        games.brennan.dungeontrain.ship.sable.SableHoldingIndex.clear();
        // A regenerated train re-rolls every index, so last train's identities must not survive
        // to be reported for the new one.
        PlacedCarriageFacts.clear();
        MemorialRooms.clear();
        // The stopped-tick counts go with the ids they are keyed on: the train being wiped here is
        // the only thing they described, and a fresh train must start from zero.
        TrainMotionFreeze.clear();
        TrainCarriageAppender.clearSettleTracker();
    }

    /**
     * Forget every train but {@code surviving}. Emptying the stores here made the appender take a train
     * someone was riding in another dimension for one with no groups: it built groups that already
     * existed, and the copies pushed the train apart (report CCQ2TV14).
     */
    private static void forgetTrainsExcept(Set<UUID> surviving, ServerLevel level) {
        Trains.retainTrains(surviving);
        Set<UUID> groups = new HashSet<>();
        for (UUID trainId : surviving) {
            for (ManagedShip ship : Trains.knownGroups(trainId).values()) {
                if (ship != null) groups.add(ship.subLevelId());
            }
        }
        games.brennan.dungeontrain.ship.sable.SableHoldingIndex.retain(groups);
        // PlacedCarriageFacts is keyed by carriage index alone, so it cannot be split by train. The new
        // train writes its own facts over the indices it places.
        MemorialRooms.retainTrains(surviving);
        TrainMotionFreeze.retainTrains(surviving);
        TrainCarriageAppender.retainTrains(surviving, groups, level.dimension());
        LOGGER.info("[DungeonTrain] Wiping the train in {}; {} train(s) in other dimensions kept",
            level.dimension().location(), surviving.size());
    }

    /**
     * Load every group of this level's known trains back from Sable holding, so the delete pass
     * sees them in {@code findAll()}. {@code Shipyard.delete} cannot reach a held group, and one
     * left there comes back when a player nears it, as a second train with its own trainId.
     * Deleting a live sub-level is permanent.
     *
     * @return the sub-level ids asked back
     */
    private static Set<UUID> wakeHeldGroups(ServerLevel level) {
        Shipyard shipyard = Shipyards.of(level);
        Set<UUID> woken = new HashSet<>();
        for (UUID trainId : Trains.registeredTrainIds()) {
            for (ManagedShip ship : Trains.knownGroups(trainId).values()) {
                if (ship == null || ship.isResident()) continue;
                if (!(ship.getKinematicDriver() instanceof TrainTransformProvider p)) continue;
                if (!level.dimension().equals(p.getDimensionKey())) continue;
                UUID id = ship.subLevelId();
                if (shipyard.isHeld(id) && shipyard.reloadFromHolding(id)) woken.add(id);
            }
        }
        if (!woken.isEmpty()) {
            LOGGER.info("[DungeonTrain] Woke {} held group(s) in {} to delete them", woken.size(), level.dimension().location());
        }
        return woken;
    }

    /** A snatch can succeed at the API and still load nothing; such a group can come back later. */
    private static void warnIfNotWoken(Set<UUID> woken, List<ManagedShip> trains) {
        Set<UUID> missing = new HashSet<>(woken);
        trains.forEach(ship -> missing.remove(ship.subLevelId()));
        if (!missing.isEmpty()) {
            LOGGER.warn("[DungeonTrain] {} held group(s) did not load and may come back as a second train: {}", missing.size(), missing);
        }
    }

    /**
     * Cap on synchronous full shared-carriage captures per wipe. A capture
     * reads the whole carriage footprint on the server thread, so a wide
     * window (20+ carriages, each able to host a shared build) would stall
     * the tick badly without a ceiling. Past the cap the lease is still
     * returned, just without a final capture — the deltas already streamed
     * to the relay cover all but the last sub-second of edits. Mirrors
     * {@code TrainCarriageAppender.MAX_SHARED_CAPTURES_PER_CULL}.
     */
    private static final int MAX_SHARED_CAPTURES_PER_WIPE = 8;

    /**
     * Hand every shared carriage riding on {@code doomed} back to the relay —
     * final flush + lease return — and drop it from
     * {@link SharedCarriageRegistry}, BEFORE any of those sub-levels are
     * deleted. Without this a train wipe strands each lease until its ~1h
     * TTL, leaks a registry entry per sub-level, and loses any un-flushed
     * player edits along with the destroyed plot.
     *
     * <p>The ordering constraint is {@code finalFlushAndReturn}'s own: the
     * capture is synchronous against the live plot, so it MUST run on the
     * server thread and before deletion. Same teardown shape as
     * {@code TrainCarriageAppender.cleanupGhostAnchors}, which is where this
     * was already being done correctly for the rolling-window cull.</p>
     *
     * <p>Best-effort per instance — a carriage that throws is logged and
     * skipped so one bad build can never abort the wipe.</p>
     */
    private static void returnSharedCarriages(ServerLevel level, List<ManagedShip> doomed) {
        int captured = 0;
        int deferred = 0;
        for (ManagedShip ship : doomed) {
            UUID shipId = ship.subLevelId();
            Set<UUID> sentPets = new HashSet<>();
            if (SharedCarriageRegistry.hasSubLevel(shipId)) {
                for (SharedCarriageRegistry.Instance inst : SharedCarriageRegistry.bySubLevel(shipId)) {
                    boolean allowCapture = captured < MAX_SHARED_CAPTURES_PER_WIPE;
                    try {
                        if (games.brennan.dungeontrain.event.SharedCarriageEvents.finalFlushAndReturn(inst, allowCapture)) {
                            captured++;
                        } else if (!allowCapture && inst.hasPending()) {
                            deferred++;
                        }
                    } catch (Throwable t) {
                        LOGGER.debug("[DungeonTrain] wipe: shared-carriage return failed for pIdx={}: {}",
                            inst.pIdx, t.toString());
                    }
                    sentPets.addAll(inst.uploadedPetIds()); // after the final upload, which may add to them
                }
                SharedCarriageRegistry.removeSubLevel(shipId);
            }
            // Same pet rule as the rolling-window cull: sitting pets drift with an uploaded build,
            // the rest go to their owner before the wipe deletes the carriage under them. Pets frozen
            // in despawn snapshots are handed back by ContentsSnapshotStore.clear below.
            CarriagePets.settleBeforeRemoval(level, ship, sentPets);
            ContentsSnapshotStore.removePets(level, shipId, sentPets);
        }
        if (captured > 0 || deferred > 0) {
            LOGGER.info("[DungeonTrain] wipe: returned shared carriages ({} captured, {} bare-returned past "
                + "the per-wipe capture cap — last un-flushed edits left to streamed deltas)", captured, deferred);
        }
    }

    /**
     * Clear every world block inside the sub-level's axis-aligned
     * footprint — the union of {@code subLevelLength × height × width}
     * blocks at {@code origin}, covering the BACK pad, all enclosed
     * carriage slots, and the FRONT pad in one pass.
     */
    private static int clearSubLevelVolume(ServerLevel level, BlockPos origin, int subLevelLength, CarriageDims dims) {
        int cleared = 0;
        for (int dx = 0; dx < subLevelLength; dx++) {
            for (int dy = 0; dy < dims.height(); dy++) {
                for (int dz = 0; dz < dims.width(); dz++) {
                    BlockPos pos = origin.offset(dx, dy, dz);
                    if (!level.getBlockState(pos).isAir()) {
                        // Section-local air write — no light engine, no neighbour
                        // cascade. The whole footprint is lifted into a Sable
                        // sub-level this same tick (which then re-airs the source
                        // cells), so any world-side relight here is discarded work.
                        SilentBlockOps.setBlockSectionLocal(level, pos, AIR);
                        cleared++;
                    }
                }
            }
        }
        return cleared;
    }
}

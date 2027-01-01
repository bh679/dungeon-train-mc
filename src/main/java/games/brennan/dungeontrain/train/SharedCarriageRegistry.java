package games.brennan.dungeontrain.train;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient.Credits;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient.Deaths;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/**
 * In-memory registry of the shared (relay-sourced) carriages currently resident in the world, keyed by
 * their Sable sub-level UUID. A grouped train packs several carriages into one sub-level, so each key
 * maps to a small list; a change is resolved to the right carriage by its shipyard-space AABB (with a
 * fast path when a sub-level holds exactly one shared carriage).
 *
 * <p>Populated at spawn (see {@code TrainAssembler.spawnGroup}); read by the block-change hook
 * ({@code SableBlockChangeGuardMixin}) to mark a carriage dirty on a real edit, and by
 * {@code SharedCarriageEvents} to upload/lease-manage dirty carriages. Transient — server-session
 * lifetime only; a carriage culled and re-spawned re-registers under a fresh sub-level id. Cleared on
 * server stop.</p>
 */
public final class SharedCarriageRegistry {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** subLevelId → the shared carriages hosted in that sub-level (usually one; more for grouped trains). */
    private static final Map<UUID, CopyOnWriteArrayList<Instance>> BY_SUBLEVEL = new ConcurrentHashMap<>();

    private SharedCarriageRegistry() {}

    /**
     * One shared carriage instance. Identity fields are final; relay/lease state is mutable and may be
     * updated from an async relay callback thread, so those fields are {@code volatile}.
     */
    public static final class Instance implements SharedBuild {
        public final ServerLevel level;
        public final UUID subLevelId;
        public final UUID trainId;
        public final int pIdx;
        /** Per-carriage min corner in shipyard/plot space; region is [origin, origin+dims). */
        public final BlockPos shipyardOrigin;
        public final CarriageDims dims;
        public final String variantId;
        /**
         * The relay kind this build uploads and leases as — {@code carriage} for a one-carriage slot,
         * {@code carriage_group} for a drifting Group carriage whose {@link #dims} span the whole group.
         */
        public final String kind;
        /** True once this carriage was leased from the relay pool (PR C); false for a fresh local build. */
        public final boolean leasedFromPool;
        /**
         * True when the leased build was authored by a player currently in this world — either it came
         * from the own-build path, or an ordinary pool lease turned out to be theirs. Drives the "you
         * built this" on-enter line; always false for a fresh local build.
         */
        public final boolean authoredHere;
        /**
         * Dashless uuid of the player the relay says authored this build, or "" when unknown (a fresh
         * local build, or a lease that carried no owner). {@link #authoredHere} only says the author is
         * SOMEBODY in this world — on a multiplayer server that is not enough to hand an achievement to
         * the right person, so the identity is kept alongside it.
         */
        public final String authorUuid;
        /**
         * The worldgen stage this slot sits in, resolved from its gate context at spawn. Reported on
         * submit so a build is pooled under the stage it was authored in; null when no stage covers the
         * slot, which means the build can never be shared (the relay refuses a stageless carriage).
         */
        public final String stageId;
        /**
         * Who built this carriage, as of the lease that placed it — the relay resolves the names, since
         * the contributors are players this server has never seen. {@link Credits#EMPTY} for a fresh
         * local build (nobody has contributed yet) and for a relay too old to send them.
         */
        public final Credits credits;
        /**
         * Who has died aboard this carriage, as of the lease that placed it — relay-resolved for the same
         * reason {@link #credits} are. {@link Deaths#EMPTY} for a fresh local build and for a relay too
         * old to send them.
         *
         * <p>Not final: a death that happens HERE is folded in straight away (see
         * {@link #addLocalDeath}), so a player who dies and somehow walks back aboard is told about it
         * rather than being told this carriage has a clean record. Replaced wholesale, never mutated —
         * {@link Deaths} is an immutable record.</p>
         */
        private volatile Deaths deaths;

        /** Relay row id once this carriage exists on the relay (via submit or lease); null until then. */
        private volatile Integer relayId;
        /** The relay id it was lent under, kept after the lease is gone; null when it was made here. */
        private final Integer lentId;
        /** Active lease token for save/heartbeat/return; null until submitted/leased. */
        private volatile String leaseToken;
        /**
         * Pending changed shipyard-space positions awaiting upload — deduped by pos (last-write-wins, since
         * the flush re-captures current state) and drained at flush. Replaces the old single dirty bit so
         * the flusher can send only the changed cells as a delta.
         */
        private final Set<BlockPos> outbox = ConcurrentHashMap.newKeySet();
        private final UploadTiming timing = new UploadTiming();
        /**
         * Monotonic per-carriage delta sequence, tied to the RELAY carriage identity — seeded from
         * {@code max(baseSeq, maxDeltaSeq)} on a pooled lease and NEVER reset to 0 across the cull→
         * re-register churn, so a relay drop-watermark ({@code seq <= baseSeq}) stays meaningful.
         */
        private final AtomicInteger seq;
        /** Set once this carriage is being culled — the flusher stops issuing new POSTs for it. */
        private volatile boolean culled;
        /** Coal in this build's Drifting Engine Block; -1 until something reports it. See {@link SharedBuild#fuel}. */
        private volatile int fuel = -1;
        /** The name id; see {@link SharedBuild#nameId}. */
        private volatile String nameId = "";
        /** Set when the relay asked for a re-baseline (delta log near/at full) — flusher does a full save. */
        private volatile boolean rebaseline;
        /** Set once a held lease is gone; see {@link SharedBuild#isDetached}. */
        private volatile boolean detached;
        /** Guards against overlapping submit/save/delta calls for this carriage. */
        private volatile boolean callInFlight;
        /** Last successful save/heartbeat/delta wall-clock ms (for throttling). */
        private volatile long lastContactMs;

        Instance(ServerLevel level, UUID subLevelId, UUID trainId, int pIdx, BlockPos shipyardOrigin,
                 CarriageDims dims, String variantId, boolean leasedFromPool, boolean authoredHere,
                 String authorUuid, Integer relayId, String leaseToken, int seqSeed, String stageId,
                 Credits credits, Deaths deaths, String kind) {
            this.level = level;
            this.kind = kind == null || kind.isEmpty()
                    ? SharedCarriageClient.PoolLease.KIND_CARRIAGE : kind;
            this.subLevelId = subLevelId;
            this.trainId = trainId;
            this.pIdx = pIdx;
            this.shipyardOrigin = shipyardOrigin.immutable();
            this.dims = dims;
            this.variantId = variantId;
            this.leasedFromPool = leasedFromPool;
            this.authoredHere = authoredHere;
            this.authorUuid = authorUuid == null ? "" : authorUuid;
            this.relayId = relayId;
            this.lentId = relayId;
            this.leaseToken = leaseToken;
            this.seq = new AtomicInteger(Math.max(0, seqSeed));
            this.stageId = stageId;
            this.credits = credits == null ? Credits.EMPTY : credits;
            this.deaths = deaths == null ? Deaths.EMPTY : deaths;
        }

        /** Who died aboard this carriage — the lease's log plus anything that has happened here since. */
        public Deaths deaths() { return deaths; }

        /**
         * Fold a death that just happened in THIS world into the log, so it counts immediately rather
         * than only after the build has travelled on and been leased back. The name is dropped when the
         * player has no network consent — exactly what the relay does with the same death — and it goes
         * to the FRONT, because the log reads newest-first.
         */
        public void addLocalDeath(String name) {
            Deaths cur = deaths;
            java.util.List<String> names = cur.names();
            if (name != null && !name.isEmpty()) {
                java.util.List<String> next = new java.util.ArrayList<>(names.size() + 1);
                next.add(name);
                for (String n : names) if (!n.equals(name)) next.add(n); // one traveller, named once
                names = java.util.List.copyOf(next);
            }
            deaths = new Deaths(names, cur.total() + 1);
        }

        /** Whether shipyard-space (x,y,z) falls inside this carriage's footprint. */
        public boolean contains(int x, int y, int z) {
            int ox = shipyardOrigin.getX(), oy = shipyardOrigin.getY(), oz = shipyardOrigin.getZ();
            return x >= ox && x < ox + dims.length()
                && y >= oy && y < oy + dims.height()
                && z >= oz && z < oz + dims.width();
        }

        /**
         * Whether {@code playerId} is the player the relay credits with building this carriage. False
         * whenever the author is unknown — an unattributed build must not hand anyone a "you made this"
         * achievement on the strength of standing in it.
         */
        public boolean isAuthoredBy(UUID playerId) {
            return playerId != null && !authorUuid.isEmpty()
                && authorUuid.equals(playerId.toString().replace("-", ""));
        }

        @Override public Integer relayId() { return relayId; }

        /** The relay id to report this build under: also of one handed back, whose copy still stands here. */
        public Integer reportId() { return relayId != null ? relayId : lentId; }
        @Override public String leaseToken() { return leaseToken; }
        @Override public boolean isOnRelay() { return relayId != null && leaseToken != null; }
        @Override public String stageId() { return stageId; }
        @Override public int fuel() { return fuel; }
        @Override public void setFuel(int fuel) { this.fuel = fuel; }
        @Override public String nameId() { return nameId; }
        @Override public void setNameId(String nameId) { this.nameId = nameId == null ? "" : nameId; }
        @Override public String describe() { return "pIdx=" + pIdx; }

        private final games.brennan.dungeontrain.train.visits.VisitLog visits = new games.brennan.dungeontrain.train.visits.VisitLog();

        @Override public games.brennan.dungeontrain.train.visits.VisitLog visits() { return visits; }

        @Override
        public String areaAt(BlockPos pos) {
            BlockPos at = pos.subtract(shipyardOrigin);
            return games.brennan.dungeontrain.train.visits.VisitArea.of(at.getX(), at.getY(), at.getZ(),
                    dims.length(), dims.height(), dims.width());
        }
        public boolean isCallInFlight() { return callInFlight; }
        public long lastContactMs() { return lastContactMs; }
        public boolean isCulled() { return culled; }
        public boolean hasPending() { return !outbox.isEmpty(); }

        /** Record a changed shipyard-space position for the next delta flush (no-op once culled). */
        public void enqueue(BlockPos pos) {
            if (culled) return;
            editors.changed(System.currentTimeMillis());
            queue(pos);
        }

        /** Queue a cell without asking who changed it. */
        private void queue(BlockPos pos) {
            if (culled) return;
            outbox.add(pos.immutable());
            timing.changed(System.currentTimeMillis());
        }

        private final BuildEditors editors = new BuildEditors();

        @Override public BuildEditors editors() { return editors; }
        @Override public ServerLevel level() { return level; }

        @Override public UploadTiming timing() { return timing; }

        /**
         * Snapshot the pending positions and remove exactly those (positions enqueued concurrently
         * remain queued). The caller re-captures current block state at each; on a failed upload it
         * {@link #reenqueue}s them so nothing is lost.
         */
        public Set<BlockPos> drainPending() {
            Set<BlockPos> snap = new HashSet<>(outbox);
            outbox.removeAll(snap);
            timing.sent();
            return snap;
        }

        /** Re-queue positions whose upload failed so the next flush re-captures them. */
        public void reenqueue(Collection<BlockPos> positions) {
            outbox.addAll(positions);
            timing.retryLater(System.currentTimeMillis());
        }

        /** Allocate the next strictly-increasing delta sequence (tied to the relay carriage). */
        public int nextSeq() { return seq.incrementAndGet(); }
        /** The max seq allocated so far — the {@code baseSeq} to stamp on a compacting save/return. */
        public int currentSeq() { return seq.get(); }

        public void setCallInFlight(boolean v) { this.callInFlight = v; }
        public void stampContact(long ms) { this.lastContactMs = ms; }
        /** Mark this carriage as culling — stops further enqueue + flusher POSTs (belt for the cull hook). */
        public void markCulled() {
            this.culled = true;
            parkedContainers.clear(); // release them first (finalFlushAndReturn) or they are lost with the plot
        }

        /**
         * Storage blocks whose contents a player changed without it being a gift (taking, swapping,
         * rearranging), mapped to the contents signature from BEFORE the first such change. Flagged
         * locally only — nothing is sent until {@link #releaseParked} runs, which happens when the player
         * leaves the carriage, a player is saved, or a block edit (or a gift) is flushed — so a visit costs
         * few relay deltas however many containers were looted.
         */
        private final ParkedContainers parkedContainers = new ParkedContainers();
        /**
         * Set once a real block edit lands on this carriage in this session (see
         * {@code SableBlockChangeGuardMixin}). Only matters for a fresh carriage: it is what lets parked
         * storage travel on one that is not on the relay yet (see {@link #releaseParked}).
         */
        private volatile boolean blockEditedThisSession;

        /**
         * Cells a mob broke (see {@code MobDigGoal}) before any other build edit this session. Kept
         * local: a carriage only a mob has dug into never uploads. The first real edit releases them
         * into the outbox, so the delta it sends carries the mob's holes with it.
         */
        private final Set<BlockPos> heldMobBreaks = ConcurrentHashMap.newKeySet();

        /** Cells a mob built in, in shipyard space; left out of every upload. */
        private final MobPlacedCells mobPlaced = new MobPlacedCells();

        public MobPlacedCells mobPlaced() { return mobPlaced; }

        /** Hold a mob-broken cell back from upload until a real edit lands (no-op once culled). */
        public void holdMobBreak(BlockPos pos) { if (!culled) heldMobBreaks.add(pos.immutable()); }

        public void markBlockEdited() {
            this.blockEditedThisSession = true;
            if (heldMobBreaks.isEmpty()) return;
            Set<BlockPos> snap = new HashSet<>(heldMobBreaks);
            heldMobBreaks.removeAll(snap);
            if (!culled) outbox.addAll(snap);
        }
        public boolean isBlockEditedThisSession() { return blockEditedThisSession; }
        public boolean hasParked() { return !parkedContainers.isEmpty(); }

        /**
         * Flag a storage block as changed locally. The FIRST signature wins, so the baseline stays the
         * contents before this carriage's edits however many times the container is reopened.
         */
        public void parkContainer(BlockPos pos, long sigBefore) {
            if (!culled) parkedContainers.park(pos, sigBefore);
        }

        /**
         * Forget a parked storage block — its current contents are being uploaded right now (a gift), so
         * a later withdrawal must be measured from what was just sent, not from before it.
         */
        public void unparkContainer(BlockPos pos) {
            parkedContainers.unpark(pos);
        }

        /**
         * Queue every parked container whose live contents really differ from its baseline — one emptied
         * and refilled nets to nothing — and forget them. {@code live} returns null when the container
         * cannot be read (unloaded, broken); such a cell is dropped rather than uploaded as whatever now
         * stands there (breaking a container is a block change of its own — see
         * {@link SharedCarriageChangeFilter}).
         *
         * <p>On a carriage already on the relay this always releases: taking items out must drain the
         * relay copy, or the next world to lease it is handed the same loot again. A fresh carriage is
         * different — sending anything publishes it to the pool — so it releases only once it was
         * block-edited this session (a gift publishes it on its own, after which it is on the relay).
         * Looting a fresh carriage alone keeps everything parked, so a later edit still sends it.</p>
         *
         * @return how many cells were queued
         */
        public int releaseParked(Function<BlockPos, StorageContents.Snapshot> live) {
            int queued = parkedContainers.release(isOnRelay(), blockEditedThisSession, live, this::queue);
            if (parkedContainers.isEmpty()) editors.parkedReleased(queued > 0);
            return queued;
        }

        /**
         * Set once this carriage's lease has been reported to the relay together with a real host uuid.
         * A lease claimed during world-load spawn predates any player joining the level, so it reaches
         * the relay unattributed; without a one-shot follow-up the admin view would say "unknown holder"
         * until the 5-minute idle heartbeat — which most carriages never reach, being culled first.
         */
        private volatile boolean attributed;

        public boolean isAttributed() { return attributed; }

        public void markAttributed() { this.attributed = true; }

        /**
         * Fingerprint of the DECOR entities (armor stands, item frames, paintings, end crystals) as of
         * this carriage's last successful upload, plus when the sweep last looked. Together they are how
         * an entity-only edit gets noticed: hanging an item frame changes no block, so no position is ever
         * enqueued for it and nothing else would trigger an upload. Mobs are excluded from the
         * fingerprint on purpose — see {@code CarriageEntitySnapshot.decorFingerprint}.
         */
        private volatile long entitySig;

        /**
         * Whether {@link #entitySig} holds a real baseline yet, as opposed to the {@code 0} a field
         * starts life at. It cannot be inferred from the value: {@code decorFingerprint} mixes from a
         * non-zero seed, so even an empty carriage fingerprints to something and a bare {@code 0}
         * always read as "everything has changed". A leased carriage is registered with no upload of
         * its own behind it, so without this every one of them sent a delta encoding no edit.
         */
        private volatile boolean entitySigSeeded;

        /**
         * Stamped at construction, not left at {@code 0} — an epoch-zero default makes the first
         * {@link #dueForEntityScan} call true however recently the carriage spawned, which put the
         * live-entity walk on the flusher's very next half-second pass for every carriage.
         */
        private volatile long lastEntityScanMs = System.currentTimeMillis();

        public long entitySig() { return entitySig; }

        /** Whether this carriage has a decor baseline to compare a live fingerprint against. */
        public boolean hasEntitySigBaseline() { return entitySigSeeded; }

        public void setEntitySig(long sig) {
            this.entitySig = sig;
            this.entitySigSeeded = true;
        }

        /**
         * True at most once per {@code intervalMs} — the scan walks live entities, so it must not run on
         * the flusher's half-second cadence. Stamps as it answers, so a caller cannot poll it into
         * running every pass.
         */
        public boolean dueForEntityScan(long nowMs, long intervalMs) {
            if (nowMs - lastEntityScanMs < intervalMs) return false;
            lastEntityScanMs = nowMs;
            return true;
        }

        /**
         * The lease's own {@code ents} list, held from placement until the deferred relay-entity spawn
         * puts them in the world ({@code TrainCarriageAppender.firePendingRelayEntitySpawns}); null once
         * spawned, and always null for a fresh build or a lease that carried no entities.
         *
         * <p>Every upload carries the carriage's WHOLE entity list, and the relay's fold replaces the
         * base's with it. Before the spawn fires the live carriage stands empty, so a capture then — a
         * block edit, a shutdown's final flush — would tell the relay the build has no entities, and the
         * next world to lease it would get none. While this is set, uploads carry it instead.</p>
         */
        private volatile ListTag heldRelayEnts;

        /** Hold {@code ents} as this carriage's entity list until {@link #releaseRelayEnts}. Empty holds nothing. */
        public void holdRelayEnts(ListTag ents) {
            this.heldRelayEnts = ents == null || ents.isEmpty() ? null : ents.copy();
        }

        /** The held entities are standing in the world now — uploads read them live from here on. */
        public void releaseRelayEnts() { this.heldRelayEnts = null; }

        public boolean isHoldingRelayEnts() { return heldRelayEnts != null; }

        /** The entity list an upload should carry: the held lease list while one is held, else {@code live}. */
        public ListTag entsForUpload(ListTag live) {
            ListTag held = heldRelayEnts;
            return held != null ? held.copy() : live;
        }

        /**
         * The mobs an unload has taken out of the level (see {@link ContentsEntitySnapshot}), null while
         * none are stored. They are still part of the build, but a live read no longer sees them, so
         * without this an upload told the relay they were gone. A slot of its own beside
         * {@link #heldRelayEnts}: a lease can be unloaded before its own mobs have spawned.
         */
        private volatile CarriageEntitySnapshot.Captured sweptEnts;

        public void holdSwept(CarriageEntitySnapshot.Captured swept) {
            this.sweptEnts = swept == null || swept.ents().isEmpty() ? null : swept;
        }

        /** The stored mobs are standing in the world again. */
        public void releaseSwept() { this.sweptEnts = null; }

        public boolean isHoldingSwept() { return sweptEnts != null; }

        /**
         * The entity list one upload carries: the held lease list while there is one, else what stands
         * live plus the mobs an unload has stored.
         *
         * @param live        the entities just read from the level
         * @param maxEntities the cap on one build's entities
         */
        public UploadEnts mergeForUpload(CarriageEntitySnapshot.Captured live, int maxEntities) {
            if (heldRelayEnts != null) return new UploadEnts(entsForUpload(live.ents()), "", null);
            PetRoster livePets = PetRoster.of(live.pets(), Integer.MAX_VALUE);
            CarriageEntitySnapshot.Captured swept = sweptEnts;
            if (swept == null) return new UploadEnts(live.ents(), "", livePets);
            ListTag all = live.ents().copy();
            int room = Math.max(0, Math.min(swept.ents().size(), maxEntities - all.size()));
            for (int i = 0; i < room; i++) all.add(swept.ents().getCompound(i).copy());
            return new UploadEnts(all, swept.text(), livePets.plus(PetRoster.of(swept.pets(), room)));
        }

        /** The pets in the relay's copy, as of the last upload that landed. */
        private volatile PetRoster uploadedPets = PetRoster.EMPTY;

        /** Null says nothing about pets and changes nothing. */
        @Override public void petsUploaded(PetRoster pets) {
            if (pets != null) this.uploadedPets = pets;
        }

        private volatile boolean relayFailing;

        @Override public boolean isRelayFailing() { return relayFailing; }
        @Override public void setRelayFailing(boolean failing) { this.relayFailing = failing; }

        /** Ids of the pets known to have travelled with this build: only these may be removed here. */
        public Set<UUID> uploadedPetIds() { return uploadedPets.ids(); }

        /** Whether {@code now} differs from the pets the relay's copy has. */
        public boolean petsDiffer(PetRoster now) { return now.signature() != uploadedPets.signature(); }

        public boolean needsRebaseline() { return rebaseline; }
        /** Ask the flusher to re-baseline (full save) — the relay's delta log is near/at full. */
        public void markRebaseline() { this.rebaseline = true; }
        public void clearRebaseline() { this.rebaseline = false; }

        /** Record that this carriage now lives on the relay under {@code id} with lease {@code token}. */
        public void onRelayLease(int id, String token) {
            this.relayId = id;
            this.leaseToken = token;
        }

        /** Clear relay/lease state (e.g. after a return). */
        public void clearRelayLease() {
            this.detached = true; // first, so the flusher never sees "not on the relay" without it
            this.relayId = null;
            this.leaseToken = null;
            this.uploadedPets = PetRoster.EMPTY;
        }

        @Override public boolean isDetached() { return detached; }
    }

    /**
     * What one upload says about a carriage's entities.
     *
     * @param heldText moderation text of stored mobs, which the live read could not scrape
     * @param pets     the pets in {@code ents}, or null when that is not known
     */
    public record UploadEnts(ListTag ents, String heldText, PetRoster pets) {}

    /**
     * Register a freshly-placed shared carriage. {@code seqSeed} is the delta-sequence floor tied to the
     * relay carriage — 0 for a fresh local build, or {@code max(baseSeq, maxDeltaSeq)} for one leased from
     * the pool (so its first upload's seq clears the relay's drop-watermark). {@code credits} is who built
     * it, off the lease; pass {@link Credits#EMPTY} for a fresh local build, and {@code deaths} is who
     * has died aboard it ({@link Deaths#EMPTY} likewise). {@code authorUuid} is the
     * lease's owner uuid ("" when the build is fresh or the lease carried none).
     */
    public static Instance register(ServerLevel level, UUID subLevelId, UUID trainId, int pIdx,
                                    BlockPos shipyardOrigin, CarriageDims dims, String variantId,
                                    boolean leasedFromPool, boolean authoredHere, String authorUuid,
                                    Integer relayId, String leaseToken, int seqSeed,
                                    String stageId, Credits credits, Deaths deaths) {
        return register(level, subLevelId, trainId, pIdx, shipyardOrigin, dims, variantId, leasedFromPool,
                authoredHere, authorUuid, relayId, leaseToken, seqSeed, stageId, credits, deaths,
                SharedCarriageClient.PoolLease.KIND_CARRIAGE);
    }

    /**
     * {@link #register} naming the relay kind — {@code carriage_group} for a drifting Group carriage,
     * registered once at the group's first carriage with {@code dims} spanning the whole group.
     */
    public static Instance register(ServerLevel level, UUID subLevelId, UUID trainId, int pIdx,
                                    BlockPos shipyardOrigin, CarriageDims dims, String variantId,
                                    boolean leasedFromPool, boolean authoredHere, String authorUuid,
                                    Integer relayId, String leaseToken, int seqSeed,
                                    String stageId, Credits credits, Deaths deaths, String kind) {
        Instance inst = new Instance(level, subLevelId, trainId, pIdx, shipyardOrigin, dims, variantId,
                leasedFromPool, authoredHere, authorUuid, relayId, leaseToken, seqSeed, stageId, credits, deaths,
                kind);
        BY_SUBLEVEL.computeIfAbsent(subLevelId, k -> new CopyOnWriteArrayList<>()).add(inst);
        LOGGER.debug("[DungeonTrain] Registered shared carriage variant={} pIdx={} subLevel={} leased={} own={} stage={}.",
                variantId, pIdx, subLevelId, leasedFromPool, authoredHere, stageId);
        return inst;
    }

    /**
     * Resolve the shared carriage a block change at shipyard-space (x,y,z) belongs to, or null. Always
     * matches by footprint AABB — a grouped train packs several carriages (some not shared) into one
     * sub-level, so a bare "one entry" shortcut would misattribute a neighbour's edit.
     */
    public static Instance resolve(UUID subLevelId, int x, int y, int z) {
        List<Instance> list = BY_SUBLEVEL.get(subLevelId);
        if (list == null || list.isEmpty()) return null;
        for (Instance inst : list) {
            if (inst.contains(x, y, z)) return inst;
        }
        return null;
    }

    /** Whether any shared carriage is registered under {@code subLevelId} (cheap hot-path pre-check). */
    public static boolean hasSubLevel(UUID subLevelId) {
        List<Instance> list = BY_SUBLEVEL.get(subLevelId);
        return list != null && !list.isEmpty();
    }

    /** A snapshot of the shared carriages hosted in {@code subLevelId} (empty if none) — for the cull hook. */
    public static List<Instance> bySubLevel(UUID subLevelId) {
        CopyOnWriteArrayList<Instance> list = BY_SUBLEVEL.get(subLevelId);
        return list == null ? java.util.Collections.emptyList() : new ArrayList<>(list);
    }

    /** Snapshot of every registered instance (for the events tick). */
    public static List<Instance> all() {
        List<Instance> out = new ArrayList<>();
        for (CopyOnWriteArrayList<Instance> list : BY_SUBLEVEL.values()) out.addAll(list);
        return out;
    }

    /** Drop every instance under {@code subLevelId} (e.g. the group was culled/returned). */
    public static void removeSubLevel(UUID subLevelId) {
        BY_SUBLEVEL.remove(subLevelId);
    }

    /** Drop a single instance. */
    public static void remove(Instance inst) {
        CopyOnWriteArrayList<Instance> list = BY_SUBLEVEL.get(inst.subLevelId);
        if (list != null) {
            list.remove(inst);
            if (list.isEmpty()) BY_SUBLEVEL.remove(inst.subLevelId, list);
        }
    }

    public static void clear() {
        BY_SUBLEVEL.clear();
    }
}

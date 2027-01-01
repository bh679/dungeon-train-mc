package games.brennan.dungeontrain.portal.tribute;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.compat.photo.album.TributePhotos;
import games.brennan.dungeontrain.compat.vista.TvBlocks;
import games.brennan.dungeontrain.compat.vista.TvPowerToggle;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.event.BoardingProgressEvents;
import games.brennan.dungeontrain.event.PortalCarriageEvents;
import games.brennan.dungeontrain.event.RespawnDimensionEvents;
import games.brennan.dungeontrain.event.StartingBookEvents;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.TributeRoomSavedPacket;
import games.brennan.dungeontrain.net.TributeRoomVisitStatePacket;
import games.brennan.dungeontrain.net.PortalRoomSkyPacket;
import games.brennan.dungeontrain.portal.PortalCarriageBuilder;
import games.brennan.dungeontrain.portal.PortalCarriageLayout;
import games.brennan.dungeontrain.portal.PortalClear;
import games.brennan.dungeontrain.portal.PortalCorridorKind;
import games.brennan.dungeontrain.portal.PortalCorridorMask;
import games.brennan.dungeontrain.portal.PortalExitCopies;
import games.brennan.dungeontrain.portal.PortalRoomLayout;
import games.brennan.dungeontrain.portal.PortalRoomSettings;
import games.brennan.dungeontrain.portal.PortalRoomTiling;
import games.brennan.dungeontrain.portal.PortalStructure;
import games.brennan.dungeontrain.portal.PortalTestSweep;
import games.brennan.dungeontrain.portal.PortalTwinLanes;
import games.brennan.dungeontrain.portal.PortalTwinRegion;
import games.brennan.dungeontrain.portal.PortalTwinSpace;
import games.brennan.dungeontrain.ship.sable.DeadRiderServerCarry;
import games.brennan.dungeontrain.ship.sable.DeathBodyRagdoll;
import games.brennan.dungeontrain.train.CarriageBlockSnapshot;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.StagePlacementScope;
import games.brennan.dungeontrain.train.Trains;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.mehvahdjukaar.vista.common.tv.TVBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.primitives.AABBdc;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.Level;
import net.minecraft.resources.ResourceKey;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Set;
import java.util.Map;
import java.util.UUID;

/**
 * The death visit, start to finish: stand the player's tribute room up in its private band, respawn them
 * into it in front of the TV, and when they are done capture the room, save it, sweep the site and
 * send them on — to the train, or (singleplayer) to the next world.
 *
 * <p>The stamp is the portal test rig's ({@code PortalTestCommand.runTestScoped}) with the room's blob
 * in place of its template, so what stands is laid by the same code a drifted room is.</p>
 */
public final class TributeRoomVisitService {

    private static final Logger LOGGER = LogUtils.getLogger();

    private TributeRoomVisitService() {}

    /**
     * A room stood ahead of the visit, while the perks menu still shows: everything the stamp needs
     * done, so {@link #begin} only has to move the player in. Discarded if they never come.
     */
    record Prepared(int slot, ResourceKey<Level> deathDim, Vec3 deathPos, PortalStructure structure, BoundingBox window,
                    BoundingBox room, TributeMainScreen.Screen screen, TributeRoomCamera.Pose pose,
                    TributeRoomBlob blob, List<BoundingBox> tubes, PortalCarriageLayout layout) {}

    /** What {@link #begin} did: moved them in, will move them in once the room stands, or cannot. */
    public enum BeginResult { STARTED, PENDING, REFUSED }

    /** A site to clear once its visitor has gone; its slot stays taken and its room ticket held until then. */
    private record Sweep(UUID player, int slot, BoundingBox window, long dueTick, String who) {}

    private static final Map<UUID, Prepared> PREPARED = new ConcurrentHashMap<>();
    /** Rooms still being stood up, a step a tick ({@link TributeRoomStandJob}). */
    private static final Map<UUID, TributeRoomStandJob> JOBS = new ConcurrentHashMap<>();
    /** Players whose visit was cut short, waiting alive for their room to stand again ({@link #resume}). */
    private static final Map<UUID, Resuming> RESUMING = new ConcurrentHashMap<>();

    /**
     * @param record the visit that was cut short; null for one that began at the main menu ({@link #beginFromMenu})
     * @param spot   where they are held meanwhile: inside where the room is going to stand.
     */
    private record Resuming(@Nullable TributeVisitRecord record, Vec3 spot) {}

    private static final List<Sweep> SWEEPS = java.util.Collections.synchronizedList(new ArrayList<>());
    /**
     * Bumped when the server stops. The statics outlive a singleplayer world, so a file read that lands
     * after the world is gone must not put anything back.
     */
    private static volatile int epoch;

    /** Whether {@code player} logged back in to a visit whose room is not standing yet. */
    public static boolean isResuming(UUID player) {
        return RESUMING.containsKey(player);
    }

    /**
     * Start standing {@code dead}'s room now, in the background, so the visit that follows the perks
     * menu opens at once. Idempotent per death. False when no room can stand (then {@link #begin} fails too).
     */
    public static boolean prepare(ServerPlayer dead) {
        MinecraftServer server = dead.getServer();
        if (server == null || server.isHardcore() || !dead.isDeadOrDying()) return false;
        if (PREPARED.containsKey(dead.getUUID()) || JOBS.containsKey(dead.getUUID())) return true;
        // Died inside the room (their own lava, say): the old visit is saved and swept, and a fresh one stands.
        if (TributeRoomVisitSessions.isVisiting(dead.getUUID())) end(dead, false);
        return startJob(server, dead, TributeRoomKeys.keyFor(server.overworld(), dead), dead.level().dimension(), dead.position()) != null;
    }

    /** A room stood ahead, or still standing, that nobody came to: swept, its tickets let go. */
    public static void discardPrepared(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        Prepared prepared = PREPARED.remove(player.getUUID());
        if (prepared != null) {
            TributeRoomVisitTickets.releaseDeathSpot(server.getLevel(prepared.deathDim()), prepared.deathPos(), player.getUUID());
            queueSweep(server, player.getUUID(), prepared.slot(), prepared.window(), player.getName().getString());
            LOGGER.info("[DungeonTrain] tribute room: sweeping the room stood ahead for {}", player.getName().getString());
        }
        TributeRoomStandJob job = JOBS.get(player.getUUID());
        if (job != null) fail(server, job, "nobody came");
    }

    /** Where a visit in {@code slot} stands: its blob-less structure, layout, room box and sweep window. */
    record Site(PortalStructure geometry, PortalCarriageLayout layout, BlockPos roomOrigin, Vec3i roomSize, BoundingBox window) {}

    /** The site of a visit in {@code slot} in this world; null when the room does not fit its basement. No level write. */
    @Nullable
    static Site planSite(ServerLevel overworld, int slot) {
        CarriageDims dims = DungeonTrainWorldData.get(overworld).dims();
        Vec3i size = TributeRooms.size(overworld, dims);
        PortalTwinRegion region = PortalTwinSpace.basementOf(overworld);
        Vec3i roomSize = PortalCarriageBuilder.heldInRegion(region, size);
        int structureHeight = Math.max(dims.height(), roomSize.getY());
        int laneFloor = PortalTwinLanes.floorY(region.base());
        if (!roomSize.equals(size) || !PortalTwinLanes.fitsUnderWorld(region.base(), region.ceiling(), laneFloor, structureHeight)) {
            LOGGER.warn("[DungeonTrain] tribute room: {}x{}x{} does not fit this world's basement — no visit",
                size.getX(), size.getY(), size.getZ());
            return null;
        }
        PortalRoomSettings settings = PortalRoomSettings.of(TributeRooms.TEMPLATE);
        int doorHeightOffset = PortalRoomLayout.clampDoorHeightOffset(dims, roomSize.getY(), settings.doorHeightOffset().value());
        PortalStructure geometry = structureAt(TributeRoomVisitSite.originFor(slot, laneFloor, doorHeightOffset),
            roomSize, settings, null);
        PortalCarriageLayout layout = PortalCarriageBuilder.layoutFor(dims, geometry.kind());
        BlockPos roomOrigin = geometry.roomOrigin(dims, layout);
        BoundingBox window = TributeRoomCorridors.windowFor(overworld, geometry, dims);
        return new Site(geometry, layout, roomOrigin, roomSize, window);
    }

    /** Whether nothing (a visit, a room standing or stood, a sweep) is using {@code slot} right now. */
    static boolean slotFree(int slot) {
        return !takenSlots().contains(slot);
    }

    /**
     * Plan {@code dead}'s room and start it: slot, window and tickets now, the file on the IO thread, the
     * stamp once the chunks are in ({@link #tick}). Nothing is written to the level here. Null when no
     * room can stand in this world.
     */
    @Nullable
    private static TributeRoomStandJob startJob(MinecraftServer server, ServerPlayer dead, String key,
                                                ResourceKey<Level> deathDim, Vec3 deathPos) {
        ServerLevel overworld = server.overworld();
        int slot = TributeRoomVisitSite.freeSlot(takenSlots());
        Site site = planSite(overworld, slot);
        if (site == null) return null;
        PortalStructure geometry = site.geometry();
        PortalCarriageLayout layout = site.layout();
        BlockPos roomOrigin = site.roomOrigin();
        Vec3i roomSize = site.roomSize();
        BoundingBox window = site.window();
        UUID id = dead.getUUID();

        // The ticket first: the chunks load (or generate) on the worker threads while the file is read,
        // and the stamp waits for them rather than pulling them in itself.
        TributeRoomVisitTickets.holdRoom(overworld, window, id);
        TributeRoomVisitTickets.holdDeathSpot(server.getLevel(deathDim), deathPos, id);
        int myEpoch = epoch;
        TributeRoomStandJob job = new TributeRoomStandJob(id, dead.getName().getString(), myEpoch, slot, key,
            deathDim, deathPos, geometry, layout, roomOrigin, roomSize, window, System.nanoTime());
        JOBS.put(id, job);
        // A room an earlier visit could not save is written first, on the thread the file is read on, so
        // this visit is stood from it. Otherwise this visit's own record and save would take its place.
        TributeRoomStore.supplyIo(() -> {
            TributeVisitRecordStore.DEFAULT.bringBack(id);
            TributeVisitWaitingRoom.Outcome waiting = TributeVisitWaitingRoom.write(TributeVisitRecordStore.DEFAULT,
                id, key, TributeVisitWaitingRoom.ON_IO);
            // This visit's own record is about to take that one's place.
            if (waiting == TributeVisitWaitingRoom.Outcome.OTHER_SIZE) {
                TributeVisitRecordStore.DEFAULT.setAside(id, key, "the room saved now is another size");
            }
            if (waiting != TributeVisitWaitingRoom.Outcome.NONE) {
                LOGGER.info("[DungeonTrain] tribute room: {}'s room under '{}' was waiting to be saved since an earlier visit: {}",
                    job.playerName, key, waiting);
            }
            return new Read(waiting.stillWaiting(), TributeRoomStore.load(id, key));
        }).whenComplete((read, error) -> server.execute(() -> {
            if (myEpoch != epoch || JOBS.get(id) != job) return;
            if (error != null) {
                LOGGER.warn("[DungeonTrain] tribute room: could not read {}'s room — starting from the default: {}",
                    job.playerName, error.toString());
            }
            job.waitingRoomUnsaved = read != null && read.waitingRoomUnsaved();
            job.loaded = read == null ? java.util.Optional.empty() : read.saved();
            job.loadedNs = System.nanoTime();
        }));
        return job;
    }

    /** What the IO thread found for a room about to stand: the file, and whether an earlier visit's room still waits. */
    private record Read(boolean waitingRoomUnsaved, java.util.Optional<TributeRoomBlob> saved) {}

    private static PortalStructure structureAt(BlockPos origin, Vec3i roomSize, PortalRoomSettings settings,
                                               @Nullable games.brennan.dungeontrain.portal.PortalRoomBlob blob) {
        return new PortalStructure(origin, TributeRooms.TEMPLATE, roomSize, settings,
            PortalRoomTiling.base(), PortalExitCopies.NONE, PortalRoomTiling.Tile.BASE, PortalCorridorKind.DEFAULT,
            PortalStructure.NO_SALT, blob);
    }

    /** Whether {@code owner}'s room is being stood, stands for a visit (theirs or anybody's), or is being cleared. */
    static boolean isInUse(UUID owner) {
        if (JOBS.containsKey(owner) || PREPARED.containsKey(owner) || RESUMING.containsKey(owner)
            || TributeRoomVisitSessions.isVisiting(owner)) return true;
        String id = TributeRoomStore.dashless(owner);
        if (TributeRoomVisitSessions.all().stream().anyMatch(s -> s.blob().owner().equals(id))) return true;
        synchronized (SWEEPS) {
            return SWEEPS.stream().anyMatch(s -> s.player().equals(owner));
        }
    }

    /** Every slot a visit, a room stood ahead, a room standing or a sweep still holds. */
    private static Set<Integer> takenSlots() {
        Set<Integer> taken = new java.util.HashSet<>(TributeRoomVisitSessions.takenSlots());
        for (Prepared p : PREPARED.values()) taken.add(p.slot());
        for (TributeRoomStandJob j : JOBS.values()) taken.add(j.slot);
        synchronized (SWEEPS) {
            for (Sweep s : SWEEPS) taken.add(s.slot());
        }
        return taken;
    }

    // ---- the tick --------------------------------------------------------------

    /** Server tick: sweeps that are due, then one step of every room being stood. */
    public static void tick(MinecraftServer server) {
        if (JOBS.isEmpty() && SWEEPS.isEmpty() && PREPARED.isEmpty()) return;
        runDueSweeps(server);
        dropRevived(server);
        holdResuming(server);
        for (TributeRoomStandJob job : List.copyOf(JOBS.values())) {
            if (JOBS.get(job.player) != job) continue;
            try {
                step(server, job);
            } catch (Throwable t) {
                LOGGER.error("[DungeonTrain] tribute room: standing {}'s room failed", job.playerName, t);
                fail(server, job, "it threw " + t);
            }
        }
    }

    /**
     * A room standing, or stood, for someone alive again without having come (a revive, a command): let
     * go, so its slot and tickets do not wait for them to log out. A visitor is alive too, but is not here.
     */
    private static void dropRevived(MinecraftServer server) {
        if (JOBS.isEmpty() && PREPARED.isEmpty()) return;
        java.util.Set<UUID> ids = new java.util.HashSet<>(JOBS.keySet());
        ids.addAll(PREPARED.keySet());
        for (UUID id : ids) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null || player.isDeadOrDying() || RESUMING.containsKey(id)
                || TributeRoomVisitSessions.isVisiting(id)) continue;
            LOGGER.info("[DungeonTrain] tribute room: {} is alive again without visiting — letting their room go", player.getName().getString());
            discardPrepared(player);
        }
    }

    private static void step(MinecraftServer server, TributeRoomStandJob job) {
        // Someone going back to their visit has no recap to fall back to, only their items to lose: they wait.
        if (job.beginOverdue(System.currentTimeMillis()) && !RESUMING.containsKey(job.player)) {
            fail(server, job, "not ready within " + TributeRoomStandJob.BEGIN_DEADLINE_MS + " ms of Next");
            return;
        }
        ServerLevel overworld = server.overworld();
        CarriageDims dims = DungeonTrainWorldData.get(overworld).dims();
        switch (job.phase) {
            case LOADING -> {
                if (job.loaded == null) return;
                ServerPlayer player = server.getPlayerList().getPlayer(job.player);
                if (player == null) {
                    fail(server, job, "they left");
                    return;
                }
                // Stood from that file, this visit's save would take the waiting room's place. Someone going
                // back to a visit that was cut short has their items at stake, so they are stood all the same.
                Resuming back = RESUMING.get(job.player);
                if (job.waitingRoomUnsaved && (back == null || back.record() == null)) {
                    if (job.beginRequested) TributeVisitRestore.tellNotSaved(player);
                    fail(server, job, "the room from an earlier visit still does not save");
                    return;
                }
                // Filed under the key the visit began with, whatever the player's key is by now: the
                // visit saves back to the room it loaded (TributeVisitRoom.keyOf).
                TributeRoomBlob stood = TributeRoomStore.orDefault(overworld, player, dims, job.key, job.loaded).orElse(null);
                if (stood == null) {
                    fail(server, job, "no room and no template");
                    return;
                }
                if (stood != job.loaded.orElse(null)) {
                    job.startTemplate = TributeRoomStarts.pick(overworld, stood.owner(), job.key, dims);
                    LOGGER.info("[DungeonTrain] tribute room: {} has no saved room under '{}' — starting from '{}'",
                        job.playerName, job.key, job.startTemplate);
                }
                TributeRoomBlob blob = stood.withKey(job.key);
                blob = blob.withSnapshot(TributePhotos.show(server, blob.snapshot()));
                job.blob = blob;
                job.structure = structureAt(job.geometry.origin(), job.roomSize, job.geometry.settings(), blob.toPortalRoomBlob());
                job.phase = TributeRoomStandJob.Phase.CHUNKS;
                stepChunks(overworld, job);
            }
            case CHUNKS -> stepChunks(overworld, job);
            case STAMP_ROOM -> {
                long t0 = System.nanoTime();
                job.laid = true;
                // The room as saved, then (next tick) the visit's own entrance and exit tubes against its
                // doors — not the pair corridors a room gets on the train (TributeRoomCorridors).
                StagePlacementScope.run(PortalCarriageBuilder.stageIdFor(overworld, TributeRooms.PAIR_KEY, dims),
                    () -> {
                        PortalCarriageBuilder.stampRoomFromBlob(overworld, job.roomOrigin, job.roomSize,
                            job.structure.blob(), TributeRooms.PAIR_KEY);
                        // A starting room rolls its author's block variants once; the visit's save keeps them.
                        if (job.startTemplate != null) {
                            PortalCarriageBuilder.rollRoomVariants(overworld, job.roomOrigin, job.startTemplate, job.roomSize,
                                TributeRoomStarts.variantIndex(job.blob.owner(), job.key), TributeRooms.PAIR_KEY);
                        }
                    });
                job.stampRoomMs = TributeRoomStandJob.ms(System.nanoTime() - t0);
                job.phase = TributeRoomStandJob.Phase.STAMP_DRESS;
            }
            case STAMP_DRESS -> {
                long t0 = System.nanoTime();
                job.tubes = TributeRoomCorridors.stamp(overworld, job.roomOrigin, job.roomSize, dims);
                TributeRoomHeads.dress(overworld, job.roomOrigin, job.roomSize, job.blob.owner(), job.blob.ownerName());
                TributeRoomFloor.lay(overworld, job.roomOrigin, job.roomSize);
                TributeTvRepair.repair(overworld, job.roomOrigin, dims, job.playerName);
                TvBlocks.tuneTributeTvs(overworld, job.room);
                TributeTvButton.place(overworld, job.room);
                games.brennan.dungeontrain.tribute.TributeRoomChests.ensure(overworld, job.room, dims);
                job.stampDressMs = TributeRoomStandJob.ms(System.nanoTime() - t0);
                job.phase = TributeRoomStandJob.Phase.FINISH;
            }
            case FINISH -> finish(server, overworld, job);
        }
    }

    private static void stepChunks(ServerLevel overworld, TributeRoomStandJob job) {
        if (!TributeRoomVisitTickets.ready(overworld, job.window)) {
            long waited = TributeRoomStandJob.ms(System.nanoTime() - job.loadedNs);
            if (!job.slowLogged && waited >= TributeRoomStandJob.SLOW_CHUNKS_LOG_MS) {
                job.slowLogged = true;
                LOGGER.info("[DungeonTrain] tribute room: {}'s room is still waiting on its chunks after {} ms", job.playerName, waited);
            }
            return;
        }
        job.chunksNs = System.nanoTime();
        job.phase = TributeRoomStandJob.Phase.STAMP_ROOM;
    }

    private static void finish(MinecraftServer server, ServerLevel overworld, TributeRoomStandJob job) {
        long t0 = System.nanoTime();
        BoundingBox laidWindow = TributeRoomCorridors.window(job.room, job.tubes);
        if (!laidWindow.equals(job.window)) {
            LOGGER.warn("[DungeonTrain] tribute room: {}'s room laid {} but was ticketed for {}", job.playerName, laidWindow, job.window);
        }
        TributeMainScreen.Screen screen = TributeMainScreen.find(overworld, job.room).orElse(null);
        if (screen == null) {
            LOGGER.warn("[DungeonTrain] tribute room: {}'s room has no TV — sweeping it and skipping the visit", job.playerName);
            fail(server, job, "no TV");
            return;
        }
        TributeRoomCamera.Pose pose = TributeArrivalSpot.pose(overworld, job.room, screen);
        powerOn(overworld, screen.blocks());
        job.finishMs = TributeRoomStandJob.ms(System.nanoTime() - t0);
        Prepared prepared = new Prepared(job.slot, job.deathDim, job.deathPos, job.structure, job.window, job.room,
            screen, pose, job.blob, job.tubes, job.layout);
        JOBS.remove(job.player, job);
        PREPARED.put(job.player, prepared);
        LOGGER.info("[DungeonTrain] tribute room: stood {}'s room (rev {}) at slot {}, window {} — timings: {}",
            job.playerName, job.blob.revision(), job.slot, job.window, job.timings(System.nanoTime()));
        if (!job.beginRequested) return;
        ServerPlayer player = server.getPlayerList().getPlayer(job.player);
        if (player == null) {
            discardPreparedById(server, job.player, job.playerName);
            return;
        }
        if (begin(player) == BeginResult.REFUSED) DungeonTrainNet.sendTo(player, TributeRoomVisitStatePacket.none());
    }

    /**
     * Give up on {@code job}: tickets let go and anything laid swept (the slot stays taken until it is),
     * and a client that asked for the visit told none is coming.
     */
    private static void fail(MinecraftServer server, TributeRoomStandJob job, String why) {
        if (!JOBS.remove(job.player, job)) return;
        LOGGER.info("[DungeonTrain] tribute room: gave up standing {}'s room ({}) in phase {}, {}/{} chunk(s) in, after {} ms",
            job.playerName, why, job.phase, TributeRoomVisitTickets.loaded(server.overworld(), job.window),
            TributeRoomVisitTickets.waitedOn(job.window), TributeRoomStandJob.ms(System.nanoTime() - job.startedNs));
        TributeRoomVisitTickets.releaseDeathSpot(server.getLevel(job.deathDim), job.deathPos, job.player);
        if (job.laid) {
            queueSweep(server, job.player, job.slot, job.window, job.playerName);
        } else {
            TributeRoomVisitTickets.releaseRoom(server.overworld(), job.window, job.player);
        }
        if (!job.beginRequested) return;
        ServerPlayer player = server.getPlayerList().getPlayer(job.player);
        if (player == null) return;
        Resuming resuming = RESUMING.remove(job.player);
        if (resuming != null) endUnstood(player, resuming.record());
        DungeonTrainNet.sendTo(player, TributeRoomVisitStatePacket.none());
    }

    /**
     * Stand {@code player}'s room again and put them back in it: their visit in this world was cut short
     * ({@link TributeVisitRestore}, which has already given them back what they carried). They are alive,
     * and held where the room is going to be until it stands: never on the train, where they could hand
     * things on and come back to the record's copies.
     */
    static void resume(ServerPlayer player, TributeVisitRecord record) {
        MinecraftServer server = player.getServer();
        TributeVisitRecord.Visit visit = record.visit();
        net.minecraft.resources.ResourceLocation dim = net.minecraft.resources.ResourceLocation.tryParse(visit.deathDim());
        ResourceKey<Level> deathDim = dim == null ? Level.OVERWORLD
            : ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION, dim);
        if (server.getLevel(deathDim) == null) deathDim = Level.OVERWORLD;
        // Under the key the visit began with, which is where its room was put back (TributeVisitRestore).
        TributeRoomStandJob job = startJob(server, player, resumeKey(record), deathDim, new Vec3(visit.x(), visit.y(), visit.z()));
        if (job == null) {
            endUnstood(player, record);
            return;
        }
        holdUntilStood(server, player, job, record);
    }

    /**
     * Stand {@code player}'s room and put them in it, alive, with no death before it: the main menu's
     * tribute room button, in the world it made ({@link TributeMenuVisit}). They wait where the room is going
     * to be, as {@link #resume} has them wait, and leave it as after any death. False when no room can stand
     * in this world, or one already does for them; they are left where they are.
     */
    static boolean beginFromMenu(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        UUID id = player.getUUID();
        if (server == null || server.isHardcore() || player.isDeadOrDying()) return false;
        if (TributeRoomVisitSessions.isVisiting(id) || JOBS.containsKey(id) || PREPARED.containsKey(id)) return false;
        TributeRoomStandJob job = startJob(server, player, TributeRoomKeys.keyFor(server.overworld(), player), player.level().dimension(), player.position());
        if (job == null) return false;
        holdUntilStood(server, player, job, null);
        LOGGER.info("[DungeonTrain] tribute room: {} came from the main menu — standing their room, slot {}",
            player.getName().getString(), job.slot);
        return true;
    }

    /** Hold the living {@code player} where {@code job}'s room is going to stand, and move them in when it does. */
    private static void holdUntilStood(MinecraftServer server, ServerPlayer player, TributeRoomStandJob job,
                                       @Nullable TributeVisitRecord record) {
        Vec3 spot = new Vec3(job.roomOrigin.getX() + job.roomSize.getX() / 2.0, job.roomOrigin.getY() + 1.0,
            job.roomOrigin.getZ() + job.roomSize.getZ() / 2.0);
        RESUMING.put(player.getUUID(), new Resuming(record, spot));
        player.stopRiding();
        player.teleportTo(server.overworld(), spot.x, spot.y, spot.z, player.getYRot(), player.getXRot());
        job.requestBegin(System.currentTimeMillis());
    }

    /** The room key a visit that was cut short stands again under: its room's own, not the player's of today. */
    static String resumeKey(TributeVisitRecord record) {
        return TributeVisitRoom.key(record.room(), record.key());
    }

    /**
     * No room can stand for a visit to go back to: it ends as Board anew would have ended it. One that began
     * at the main menu (no {@code record}) took nothing and gave nothing, so its run simply starts on the train.
     */
    private static void endUnstood(ServerPlayer player, @Nullable TributeVisitRecord record) {
        if (record == null) {
            LOGGER.warn("[DungeonTrain] tribute room: {}'s room cannot stand for a visit from the main menu; their run starts on the train",
                player.getName().getString());
            placeOnTrain(player);
            return;
        }
        LOGGER.warn("[DungeonTrain] tribute room: {}'s room cannot stand again; their visit ends here", player.getName().getString());
        takeBack(player, !record.kit().isEmpty());
        TributeVisitRecordStore.DEFAULT.delete(record.player(), record.key());
        placeOnTrain(player);
    }

    /** Nothing stands under someone waiting for their room: they neither fall nor are hurt by it. */
    private static void holdResuming(MinecraftServer server) {
        for (Map.Entry<UUID, Resuming> e : RESUMING.entrySet()) {
            ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
            if (player == null || player.isDeadOrDying()) continue;
            player.setDeltaMovement(Vec3.ZERO);
            player.resetFallDistance();
            Vec3 spot = e.getValue().spot();
            player.teleportTo(spot.x, spot.y, spot.z);
        }
    }

    private static void discardPreparedById(MinecraftServer server, UUID id, String who) {
        Prepared prepared = PREPARED.remove(id);
        if (prepared == null) return;
        TributeRoomVisitTickets.releaseDeathSpot(server.getLevel(prepared.deathDim()), prepared.deathPos(), id);
        queueSweep(server, id, prepared.slot(), prepared.window(), who);
    }

    private static void queueSweep(MinecraftServer server, UUID player, int slot, BoundingBox window, String who) {
        SWEEPS.add(new Sweep(player, slot, window, server.getTickCount() + 1L, who));
    }

    /** Clear each site whose visitor has gone, then let go of its chunks. A tick after they left, never inside it. */
    private static void runDueSweeps(MinecraftServer server) {
        List<Sweep> due = new ArrayList<>();
        synchronized (SWEEPS) {
            java.util.Iterator<Sweep> it = SWEEPS.iterator();
            while (it.hasNext()) {
                Sweep s = it.next();
                if (s.dueTick() <= server.getTickCount()) {
                    due.add(s);
                    it.remove();
                }
            }
        }
        ServerLevel overworld = server.overworld();
        for (Sweep s : due) {
            long t0 = System.nanoTime();
            int cleared = PortalClear.clearBox(overworld, s.window(), PortalCorridorMask.NONE);
            int removed = PortalTestSweep.discardMobs(overworld, s.window());
            TributeRoomVisitTickets.releaseRoom(overworld, s.window(), s.player());
            LOGGER.info("[DungeonTrain] tribute room: swept {}'s site at slot {} — {} block(s), {} mob(s), {} ms",
                s.who(), s.slot(), cleared, removed, TributeRoomStandJob.ms(System.nanoTime() - t0));
        }
    }

    // ---- the visit -------------------------------------------------------------

    /**
     * Stand {@code dead} in their tribute room: at once when it stood ahead, else as soon as it does
     * ({@link BeginResult#PENDING}; the server answers when it is in, or tells the client none is coming).
     * {@link BeginResult#REFUSED} when the visit cannot start (hardcore, no template, the room does not
     * fit this world), in which case the caller tells the client to fall back to the full-screen recap.
     */
    public static BeginResult begin(ServerPlayer dead) {
        MinecraftServer server = dead.getServer();
        if (server == null || server.isHardcore()) return BeginResult.REFUSED;
        if (!dead.isDeadOrDying() && !RESUMING.containsKey(dead.getUUID())) {
            LOGGER.info("[DungeonTrain] tribute room: {} asked for a visit while alive — ignored", dead.getName().getString());
            discardPrepared(dead);
            return BeginResult.REFUSED;
        }
        Prepared p = PREPARED.remove(dead.getUUID());
        if (p != null) {
            moveIn(server, dead, p);
            return BeginResult.STARTED;
        }
        TributeRoomStandJob job = JOBS.get(dead.getUUID());
        if (job == null) {
            // Nothing stood ahead (an older client, or the prepare failed): stand it now.
            if (TributeRoomVisitSessions.isVisiting(dead.getUUID())) end(dead, false);
            job = startJob(server, dead, TributeRoomKeys.keyFor(server.overworld(), dead), dead.level().dimension(), dead.position());
            if (job == null) return BeginResult.REFUSED;
        }
        job.requestBegin(System.currentTimeMillis());
        LOGGER.info("[DungeonTrain] tribute room: {} pressed Next while their room is still standing ({}) — moving them in when it is",
            dead.getName().getString(), job.phase);
        return BeginResult.PENDING;
    }

    private static void moveIn(MinecraftServer server, ServerPlayer dead, Prepared p) {
        ServerLevel overworld = server.overworld();
        DungeonTrainWorldData worldData = DungeonTrainWorldData.get(overworld);
        CarriageDims dims = worldData.dims();
        TributeRoomCamera.Pose pose = p.pose();

        boolean keepInventory = overworld.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY);
        // Perks on, a legit run: death took everything, so the room hands back nothing.
        boolean loseAll = games.brennan.dungeontrain.player.LoseAllOnDeath.applies(dead);
        List<TributeRoomDeathKit.Entry> kit = TributeRoomDeathKit.take(dead.getUUID(), keepInventory || loseAll);
        // Back after a crash: they carry what they did then, so the kit is only noted, never handed out again.
        Resuming resuming = RESUMING.remove(dead.getUUID());
        TributeVisitRecord resumed = resuming == null ? null : resuming.record();
        net.minecraft.nbt.ListTag kitTag = resumed != null ? resumed.kit()
            : TributeVisitCarried.save(kit.stream().map(TributeRoomDeathKit.Entry::stack).toList(), dead.registryAccess());
        GameType previous = resumed != null ? GameType.byId(resumed.visit().gameMode()) : dead.gameMode.getGameModeForPlayer();
        ServerLevel deathLevel = server.getLevel(p.deathDim());
        UUID trainId = nearestTrain(deathLevel != null ? deathLevel : overworld, p.deathPos());
        TributeRoomVisitSessions.put(dead.getUUID(), new TributeRoomVisitSessions.Session(p.slot(), p.deathDim(),
            p.deathPos(), p.structure(), p.window(), p.room(), p.screen(), p.blob(), trainId, !kitTag.isEmpty(),
            previous, overworld.getGameTime()));

        // Alive again, in the room. The session is registered first so every respawn listener can see
        // this is a visit (RespawnDimensionEvents, StartingBookEvents) and the body's pins let go.
        DeathBodyRagdoll.release(dead);
        DeadRiderServerCarry.release(dead);
        // A bed on the train must not pull them back out of the room the tick after (TributeRespawnPoint).
        ServerPlayer fresh = dead.isDeadOrDying()
            ? TributeRespawnPoint.respawnWithoutShipPull(dead,
                d -> server.getPlayerList().respawn(d, false, Entity.RemovalReason.KILLED))
            : dead;
        // Vanilla's respawn handler points the connection at the new player itself; done here or the
        // teleport below moves the dead body and every packet keeps landing on it.
        fresh.connection.player = fresh;
        if (fresh.isPassenger()) fresh.stopRiding();
        fresh.teleportTo(overworld, pose.x(), pose.y(), pose.z(), pose.yaw(), pose.pitch());
        fresh.resetFallDistance();
        // Re-centre their chunk view on the room now, not next tick: the chunks below are sent
        // against the view, and a client whose view still sits at the death spot drops every one.
        overworld.getChunkSource().move(fresh);
        LOGGER.info("[DungeonTrain] tribute room: chunk tracking for {} — chunkPos={} lastSection={} view={}",
            fresh.getName().getString(), fresh.chunkPosition(), fresh.getLastSectionPos(), fresh.getChunkTrackingView());
        if (previous == GameType.ADVENTURE || previous == GameType.SPECTATOR) fresh.setGameMode(GameType.SURVIVAL);
        if (resumed == null) giveKit(fresh, kit);

        resendWindow(server, overworld, fresh, p.window());
        DungeonTrainNet.sendTo(fresh, TributeRoomVisitStatePacket.active(p.screen().box(), p.screen().facing(), p.tubes()));
        PortalCarriageEvents.sendRoomAmbience(dims, p.layout(), p.structure(), worldData.getTrainY(), List.of(fresh));

        LOGGER.info("[DungeonTrain] tribute room: stamped {}'s room (rev {}) at {} slot {} — standing at ({}, {}, {}) facing the TV, kit {} item(s), train {}",
            fresh.getName().getString(), p.blob().revision(), p.structure().origin(), p.slot(),
            String.format("%.1f", pose.x()), String.format("%.1f", pose.y()), String.format("%.1f", pose.z()),
            kit.size(), trainId);
        if (resuming != null && resumed == null) {
            // From the main menu: no run came before it, so nothing should be in hand. Logged so a join
            // that starts handing something out shows up here.
            int carried = 0;
            for (int i = 0; i < fresh.getInventory().getContainerSize(); i++) {
                if (!fresh.getInventory().getItem(i).isEmpty()) carried++;
            }
            LOGGER.info("[DungeonTrain] tribute room: {} arrived from the main menu carrying {} stack(s)",
                fresh.getName().getString(), carried);
        }
        TributeVisitCheckpoints.entered(fresh, kitTag);
    }

    /**
     * Back to where the visit began, facing the TV: the player walked out through a tube and then backed
     * out of the new-run warning. Nothing happens when they are no longer visiting (the visit already ended).
     */
    public static void returnToRoom(ServerPlayer player) {
        TributeRoomVisitSessions.Session session = TributeRoomVisitSessions.get(player.getUUID());
        if (session == null) {
            LOGGER.info("[DungeonTrain] tribute room: {} backed out of a new run but is no longer visiting — staying put",
                player.getName().getString());
            return;
        }
        TributeRoomCamera.Pose pose = standingPose(player.getServer().overworld(), session);
        if (player.isPassenger()) player.stopRiding();
        player.teleportTo(player.getServer().overworld(), pose.x(), pose.y(), pose.z(), pose.yaw(), pose.pitch());
        player.resetFallDistance();
        LOGGER.info("[DungeonTrain] tribute room: {} backed out of a new run — back in the room at ({}, {}, {})",
            player.getName().getString(), String.format("%.1f", pose.x()), String.format("%.1f", pose.y()),
            String.format("%.1f", pose.z()));
    }

    /**
     * Each kit stack back in the slot it was carried in (armour worn, offhand held, hotbar as it was);
     * all slotted ones first so a loose stack cannot take an armour or offhand slot, then the rest
     * wherever they fit.
     */
    private static void giveKit(ServerPlayer player, List<TributeRoomDeathKit.Entry> kit) {
        net.minecraft.world.entity.player.Inventory inv = player.getInventory();
        List<ItemStack> loose = new java.util.ArrayList<>();
        for (TributeRoomDeathKit.Entry e : kit) {
            int slot = e.slot();
            if (slot >= 0 && slot < inv.getContainerSize() && inv.getItem(slot).isEmpty()) inv.setItem(slot, e.stack());
            else loose.add(e.stack());
        }
        for (ItemStack stack : loose) inv.placeItemBackInInventory(stack);
    }

    /**
     * The client pressed Board anew. Saves, sweeps, and either places them on the train or hands the
     * run's end back. The client hears once the room is on disk: in singleplayer it leaves the world on that.
     */
    public static void endFromClient(ServerPlayer player) {
        if (!TributeRoomVisitSessions.isVisiting(player.getUUID())) return;
        MinecraftServer server = player.getServer();
        boolean newWorld = games.brennan.dungeontrain.player.SharedRun.endsWorld(server, player);
        java.util.concurrent.CompletableFuture<TributeVisitSave> saving = end(player, !newWorld);
        // The world goes on, so the new life pays here what a new world would have taken (end() stripped them).
        if (!newWorld) games.brennan.dungeontrain.player.SharedDeathToll.startNextLife(player, false);
        if (server == null) return;
        int myEpoch = epoch;
        String who = player.getName().getString();
        saving.whenComplete((saved, error) -> server.execute(() -> {
            if (error != null || saved != null && saved.failed()) {
                // They are let go all the same: the visit is already over here, and its room waits in a record
                // for their next login (TributeVisitCheckpoints#finished).
                LOGGER.warn("[DungeonTrain] tribute room: {}'s room did not reach disk as their visit ended", who);
            }
            if (myEpoch != epoch || player.hasDisconnected()) return;
            DungeonTrainNet.sendTo(player, new TributeRoomSavedPacket(newWorld));
        }));
    }

    /**
     * End {@code player}'s visit: capture the room and queue its save, clear the kit, and
     * ({@code placeOnTrain}) put them on the train. The site is swept a tick later, once they are out of
     * it. Safe when they are not visiting. Completes, off the server thread, with what became of the save.
     */
    public static java.util.concurrent.CompletableFuture<TributeVisitSave> end(ServerPlayer player, boolean placeOnTrain) {
        TributeRoomVisitSessions.Session session = TributeRoomVisitSessions.take(player.getUUID());
        if (session == null) return java.util.concurrent.CompletableFuture.completedFuture(TributeVisitSave.NOTHING);
        MinecraftServer server = player.getServer();
        if (server == null) return java.util.concurrent.CompletableFuture.completedFuture(TributeVisitSave.NOTHING);
        ServerLevel overworld = server.overworld();
        DungeonTrainWorldData worldData = DungeonTrainWorldData.get(overworld);
        CarriageDims dims = worldData.dims();

        long t0 = System.nanoTime();
        // Before the record goes: from then on only the chest's own file knows what hoppers brought.
        if (games.brennan.dungeontrain.tribute.TributeChests.flushOrOwe(player.getUUID())) {
            // And the chest the hoppers took it from, so both files agree before the record goes.
            TributeVisitChest.checkpoint(player);
        } else {
            LOGGER.error("[DungeonTrain] tribute room: {}'s Tribute Chest could not be written as their visit ended; trying again later",
                player.getName().getString());
        }
        java.util.concurrent.CompletableFuture<TributeVisitSave> saving =
            TributeVisitCheckpoints.finished(player, captureAndSave(overworld, player, session));
        long captureMs = TributeRoomStandJob.ms(System.nanoTime() - t0);
        takeBack(player, session.kitGiven());
        // Tracking was paused in the room (LifeDisqualification#isPaused); the life on the train starts
        // with nothing the room did counted: the kit worn, blocks broken, chests opened.
        games.brennan.dungeontrain.event.AchievementEvents.resetLifeState(player);
        TributeRoomVisitTickets.releaseDeathSpot(server.getLevel(session.deathDim()), session.deathPos(), player.getUUID());
        if (player.gameMode.getGameModeForPlayer() != session.previousMode()
                && session.previousMode() != GameType.ADVENTURE && session.previousMode() != GameType.SPECTATOR) {
            player.setGameMode(session.previousMode());
        }
        DungeonTrainNet.sendTo(player, TributeRoomVisitStatePacket.none());
        DungeonTrainNet.sendTo(player, PortalRoomSkyPacket.none());

        boolean placed = placeOnTrain && placeOnTrain(player);
        // The room's ticket is let go by the sweep, after the clear, so its chunks are still in when it runs.
        queueSweep(server, player.getUUID(), session.slot(), session.window(), player.getName().getString());
        // The clear pass of the ambience: with the player outside the box it lifts the room's fog and sky.
        PortalCarriageEvents.sendRoomAmbience(dims, PortalCarriageBuilder.layoutFor(dims, session.structure().kind()),
            session.structure(), worldData.getTrainY(), List.of(player));
        LOGGER.info("[DungeonTrain] tribute room: {} left — capture {} ms, save queued from rev {}, {}",
            player.getName().getString(), captureMs, session.blob().revision(),
            placed ? "placed on the train" : placeOnTrain ? "no train to place on" : "run ends on the client");
        return saving;
    }

    /**
     * The whole party is leaving for a new train and {@code player} comes along: end their visit without
     * putting them on this one. Completes with whether the room is safe on disk.
     */
    public static java.util.concurrent.CompletableFuture<Boolean> endForNewTrain(ServerPlayer player) {
        return end(player, false).handle((saved, error) -> error == null && (saved == null || !saved.failed()));
    }

    /**
     * Perks on, a legit run: nothing carried out of the room survives, XP included. Only what was put in the
     * room's chests stays. Otherwise only the kit is taken back.
     */
    private static void takeBack(ServerPlayer player, boolean kitGiven) {
        if (games.brennan.dungeontrain.player.LoseAllOnDeath.applies(player)) {
            games.brennan.dungeontrain.player.LoseAllOnDeath.strip(player);
        } else if (kitGiven) {
            player.getInventory().clearContent();
        }
    }

    private static boolean placeOnTrain(ServerPlayer player) {
        if (!RespawnDimensionEvents.placeAfterTributeRoom(player)) return false;
        StartingBookEvents.strikeAfterTributeRoom(player);
        BoardingProgressEvents.stampLifeOrigin(player);
        return true;
    }

    /**
     * {@code player} is logging out. The owner of a singleplayer world is quitting it, which ends the visit.
     * Anyone else may have quit or crashed, which look the same from here, so their visit waits for them:
     * nothing is taken from them, nobody is put on the train, and their next login stands the room again.
     */
    public static void leave(ServerPlayer player) {
        RESUMING.remove(player.getUUID());
        MinecraftServer server = player.getServer();
        TributeRoomVisitSessions.Session session = TributeRoomVisitSessions.get(player.getUUID());
        if (server == null || session == null) return;
        boolean owner = games.brennan.dungeontrain.player.SharedRun.endsWorld(server, player);
        if (owner || !TributeVisitCheckpoints.write(player, "logout")) {
            end(player, true);
            return;
        }
        TributeRoomVisitSessions.take(player.getUUID());
        TributeVisitCheckpoints.forget(player.getUUID());
        TributeRoomVisitTickets.releaseDeathSpot(server.getLevel(session.deathDim()), session.deathPos(), player.getUUID());
        queueSweep(server, player.getUUID(), session.slot(), session.window(), player.getName().getString());
        LOGGER.info("[DungeonTrain] tribute room: {} logged out of their visit; it waits for them", player.getName().getString());
    }

    /** Server stopping: nothing stood ahead, or still standing, survives it, and nothing late lands after. */
    public static void clearPrepared() {
        epoch++;
        PREPARED.clear();
        JOBS.clear();
        RESUMING.clear();
        SWEEPS.clear();
    }

    /** Server stopping: save every standing visit's room and wait for every save to land; nothing is swept (the world is going). */
    public static void saveAll(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        for (Map.Entry<UUID, TributeRoomVisitSessions.Session> entry : TributeRoomVisitSessions.entries()) {
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            // Ahead of the room, whose hoppers no longer hold the items.
            games.brennan.dungeontrain.tribute.TributeChests.flush(entry.getKey());
            if (player != null) captureAndSave(overworld, player, entry.getValue());
        }
        TributeRoomStore.flush();
    }

    /**
     * Capture the room as it stands (server thread: it reads the level) and queue its save (IO thread).
     * Completes with what became of it ({@link TributeVisitSave}). The TV must still be there.
     */
    static java.util.concurrent.CompletableFuture<TributeVisitSave> captureAndSave(ServerLevel overworld, ServerPlayer player, TributeRoomVisitSessions.Session session) {
        TributeRoomBlob saving = captureRoom(overworld, player, session).orElse(null);
        if (saving == null) return java.util.concurrent.CompletableFuture.completedFuture(TributeVisitSave.NOTHING);
        games.brennan.dungeontrain.loot.VaultFindMoves.onRoomSaved(player, session.blob().snapshot(), saving.snapshot());
        return TributeRoomWrites.LIVE.visitAsync(session.blob(), saving).thenApply(ok -> TributeVisitSave.of(ok, session.blob(), saving));
    }

    /** The room as it stands, as its next save would hold it. Server thread. Empty when its TV is gone or the read fails. */
    static java.util.Optional<TributeRoomBlob> captureRoom(ServerLevel overworld, ServerPlayer player, TributeRoomVisitSessions.Session session) {
        BoundingBox room = session.room();
        List<BlockPos> screen = session.screen().blocks();
        if (screen.stream().noneMatch(pos -> TvBlocks.isTelevision(overworld.getBlockState(pos)))) {
            LOGGER.warn("[DungeonTrain] tribute room: {}'s room has lost its TV — keeping the last save", player.getName().getString());
            return java.util.Optional.empty();
        }
        CompoundTag snapshot;
        // The TV is saved with an empty slot: whoever stands the room tunes it (TvBlocks.tuneTributeTvs),
        // and a cassette in the save is a cassette that can go stale or be the wrong one. The slots are
        // emptied for the capture only and put back, since a visit may still be running (saveAll).
        // TVs of the owner's own keep theirs, as any TV does.
        java.util.Map<BlockPos, net.minecraft.world.item.ItemStack> held = new java.util.HashMap<>();
        for (BlockPos pos : screen) {
            if (overworld.getBlockEntity(pos) instanceof net.mehvahdjukaar.vista.common.tv.TVBlockEntity tv && !tv.getItem(0).isEmpty()) {
                held.put(pos.immutable(), tv.removeItemNoUpdate(0));
            }
        }
        try {
            snapshot = CarriageBlockSnapshot.captureLevel(overworld, new BlockPos(room.minX(), room.minY(), room.minZ()),
                new Vec3i(room.getXSpan(), room.getYSpan(), room.getZSpan()), overworld.registryAccess(),
                DungeonTrainConfig.getSharedCarriageMaxEntities()).tag();
        } catch (Throwable t) {
            held.forEach((pos, stack) -> {
                if (overworld.getBlockEntity(pos) instanceof net.mehvahdjukaar.vista.common.tv.TVBlockEntity tv) tv.setItem(0, stack);
            });
            LOGGER.warn("[DungeonTrain] tribute room: could not capture {}'s room — keeping the last save: {}",
                player.getName().getString(), t.toString());
            return java.util.Optional.empty();
        }
        held.forEach((pos, stack) -> {
            if (overworld.getBlockEntity(pos) instanceof net.mehvahdjukaar.vista.common.tv.TVBlockEntity tv) tv.setItem(0, stack);
        });
        // The room outlives this world, whose pictures do not: its photos are saved pointing at kept ones.
        snapshot = TributePhotos.settle(overworld.getServer(), snapshot);
        TributeRoomBlob next = session.blob().saved(snapshot, player.getGameProfile().getName(), System.currentTimeMillis(),
            TributeVisitRoom.keyOf(session.blob(), () -> TributeRoomKeys.keyFor(overworld, player)));
        // The death this visit followed rides with the room, so a tribute TV on the train can replay it.
        LastDeathReports.Report report = LastDeathReports.peek(player.getUUID());
        if (report != null) next = next.withReport(report.bytes(), report.deathMessage(), report.atMs());
        return java.util.Optional.of(next);
    }

    // ---- helpers ---------------------------------------------------------------

    /**
     * Ship the window's chunks to the visitor whole, two ticks on: a stamp writes straight into the
     * chunk, and a chunk the client already holds (or receives from a copy taken before the stamp)
     * would otherwise show the room as it was. The same packet {@code WorldUpsideDownEvents} resends
     * a mirrored chunk with.
     */
    private static void resendWindow(MinecraftServer server, ServerLevel level, ServerPlayer player, BoundingBox window) {
        server.tell(new net.minecraft.server.TickTask(server.getTickCount() + 2, () -> {
            if (!player.isAlive() || player.hasDisconnected()) return;
            int sent = 0;
            for (int cx = window.minX() >> 4; cx <= window.maxX() >> 4; cx++) {
                for (int cz = window.minZ() >> 4; cz <= window.maxZ() >> 4; cz++) {
                    net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                    if (chunk == null) continue;
                    player.connection.send(new net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket(
                        chunk, level.getLightEngine(), null, null));
                    sent++;
                }
            }
            LOGGER.info("[DungeonTrain] tribute room: resent {} chunk(s) of the room to {}", sent, player.getName().getString());
        }));
    }

    /**
     * Where a visitor to the tribute room in {@code room} arrives: on the red carpet before its TV,
     * looking at the screen — or null when the room has no TV. The death visit and the editor's test of
     * the room both stand people here.
     */
    @Nullable
    public static TributeRoomCamera.Pose arrivalPose(ServerLevel level, BoundingBox room) {
        return TributeMainScreen.find(level, room).map(screen -> TributeArrivalSpot.pose(level, room, screen)).orElse(null);
    }

    /** Where to stand {@code session}'s visitor again: worked out afresh, as they may have built where they arrived. */
    public static TributeRoomCamera.Pose standingPose(ServerLevel overworld, TributeRoomVisitSessions.Session session) {
        return TributeArrivalSpot.pose(overworld, session.room(), session.screen());
    }

    /** Switch the screen on if the stamp left it off — the latch the TV mixin keeps takes it from there. */
    private static void powerOn(ServerLevel level, List<BlockPos> screen) {
        for (BlockPos pos : screen) {
            BlockState state = level.getBlockState(pos);
            if (!state.hasProperty(TVBlock.POWER_STATE)) continue;
            if (state.getValue(TVBlock.POWER_STATE).isOn()) return;
            TvPowerToggle.toggle(level, pos);
            return;
        }
    }

    /** The train nearest where they died, or null when none is within reach — {@code DeathSceneTargets}' own rule. */
    @Nullable
    private static UUID nearestTrain(ServerLevel level, Vec3 deathPos) {
        UUID best = null;
        double bestDist = 64.0 * 64.0;
        for (Map.Entry<UUID, List<Trains.Carriage>> train : Trains.byTrainId(level).entrySet()) {
            for (Trains.Carriage c : train.getValue()) {
                AABBdc box = c.ship().worldAABB();
                double dx = Math.max(Math.max(box.minX() - deathPos.x, 0.0), deathPos.x - box.maxX());
                double dy = Math.max(Math.max(box.minY() - deathPos.y, 0.0), deathPos.y - box.maxY());
                double dz = Math.max(Math.max(box.minZ() - deathPos.z, 0.0), deathPos.z - box.maxZ());
                double d = dx * dx + dy * dy + dz * dz;
                if (d < bestDist) {
                    bestDist = d;
                    best = train.getKey();
                }
            }
        }
        return best;
    }
}

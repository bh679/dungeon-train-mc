package games.brennan.dungeontrain.event;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.builder.BuilderCinematicService;
import games.brennan.dungeontrain.builder.BuilderSpawn;
import games.brennan.dungeontrain.builder.BuilderWorldSetup;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.debug.DebugFlags;
import games.brennan.dungeontrain.editor.EditorWelcome;
import games.brennan.dungeontrain.nap.NapWake;
import games.brennan.dungeontrain.narrative.BookUploadSuspensions;
import games.brennan.dungeontrain.net.BookSuspensionSyncPacket;
import games.brennan.dungeontrain.net.BuilderBoundsPacket;
import games.brennan.dungeontrain.player.leave.LeftBodyEvents;
import games.brennan.dungeontrain.player.leave.RejoinPlacement;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.VoidBandSyncPacket;
import games.brennan.dungeontrain.net.PrefabRegistrySyncPacket;
import games.brennan.dungeontrain.net.SpawnDeckHoldPacket;
import games.brennan.dungeontrain.ship.ManagedShip;
import games.brennan.dungeontrain.ship.Shipyards;
import games.brennan.dungeontrain.ship.sable.WorldgenForceGuard;
import games.brennan.dungeontrain.track.TrackGeometry;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.CarriagePlacer;
import games.brennan.dungeontrain.train.TrainTransformProvider;
import games.brennan.dungeontrain.train.Trains;
import games.brennan.dungeontrain.tunnel.TunnelGenerator;
import games.brennan.dungeontrain.tunnel.TunnelGeometry;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import games.brennan.dungeontrain.world.StartingDimension;
import games.brennan.dungeontrain.worldgen.WorldFloor;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.slf4j.Logger;

import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntPredicate;

/**
 * Teleports joining players to natural ground beside the corridor near
 * the train, looking at a clear above-ground stretch of track.
 *
 * <p>Placement is deferred to a {@link LevelTickEvent.Post} retry loop:
 * on a fresh world {@code TrainBootstrapEvents.onServerStarted} runs
 * synchronously, but Sable's {@code Shipyards.findAll} can return empty
 * for one or more ticks afterward (the wrapper only sees the new ship
 * after Sable's internal manager pumps). Players queued at
 * {@link PlayerEvent.PlayerLoggedInEvent} retry on each overworld tick
 * until the train resolves or {@link #MAX_RETRY_TICKS} elapses.</p>
 *
 * <p>Spawn target:</p>
 * <ol>
 *   <li>Resolve the train's world center via the kinematic driver's
 *       {@code canonicalPos} (Sable's {@code currentWorldPosition()} can
 *       return shipyard-translation coordinates rather than world-space
 *       pivot).</li>
 *   <li>Look for an X with at least {@link #X_BUFFER} non-tunnel columns
 *       on each side, scanning +X first then −X, capped at
 *       {@link #MAX_ABOVEGROUND_SCAN}. This X is BOTH the spawn anchor
 *       AND the look target, so the player is spawned well past any
 *       tunnel mouth.</li>
 *   <li>If no buffered window exists in scan range (genuinely-buried
 *       corridor), fall back: anchor at the train's X (player is on the
 *       mountain top above the buried train) and look at the first
 *       non-tunnel X (or the train's X if even that fails).</li>
 *   <li>Random perpendicular Z offset {@link #PERP_MIN}..{@link #PERP_MAX}
 *       on a random side, ±{@link #X_JITTER_MAX} X jitter so multiple
 *       players don't stack.</li>
 *   <li>Walk down through air / fluid / leaves / vines to find the surface;
 *       reject void / ceiling / fluid columns; re-roll up to
 *       {@link #MAX_ATTEMPTS} times. The fallback uses {@link #PERP_MIN}
 *       perpendicular offset — never the corridor centerline — so the
 *       player never lands on the tracks.</li>
 * </ol>
 *
 * <p>Yaw and pitch are computed from the (player → reference point) vector
 * and passed to {@code teleportTo} directly, avoiding the post-teleport
 * rotation race {@code lookAt} introduces.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PlayerJoinEvents {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Max ±X jitter around the spawn anchor per attempt. */
    private static final double X_JITTER_MAX = 30.0;

    /** Perpendicular distance from the corridor centerline. */
    private static final double PERP_MIN = 10.0;
    private static final double PERP_MAX = 40.0;

    /**
     * Min non-tunnel columns required on each side of a candidate
     * reference X. Must exceed {@link #X_JITTER_MAX} so jittered spawns
     * stay inside the clear window.
     */
    private static final int X_BUFFER = 40;

    private static final int MAX_ATTEMPTS = 20;
    private static final int VOID_CLEARANCE = 5;
    private static final int CEILING_CLEARANCE = 10;

    /** Max blocks to scan looking for a buffered above-ground window. */
    private static final int MAX_ABOVEGROUND_SCAN = 128;

    /**
     * Max perpendicular distance to walk searching for dry ground when the
     * random retry loop has exhausted its attempts (e.g. corridor crosses
     * a deep ocean). Tight cap so the player ends up near the tracks even
     * in extreme biomes — beyond this we prefer the on-train fallback over
     * spawning the player half a chunk away.
     */
    private static final int MAX_FALLBACK_PERP = 60;

    /**
     * Max blocks to slide the spawn anchor along the track when the
     * original anchor produces no LOS-clear candidates. The camera still
     * points back toward the train area, so a slide simply moves the
     * player further down the tracks to a clearer vantage point. 300
     * blocks ÷ {@code 2 * X_JITTER_MAX} stride = up to 10 retries before
     * the on-train last-resort fires.
     */
    private static final int MAX_X_SLIDE = 300;

    /**
     * Wall-clock budget for one {@link #pickPlayerTarget} call. The search runs on the server
     * thread inside a tick; a player log of 28 Sep 2026 showed it holding the thread for 61 s
     * (and 22 s at world create) while it force-generated ~330 chunk columns along the track
     * and then fell back to the on-train spawn anyway. Candidates are no longer force-generated
     * (see {@link #ensureSearchChunk}), so this only bounds the loaded-chunk scan itself; once it
     * trips, Phase B stops and Phase C (on-train) fires.
     */
    static final long SPAWN_SEARCH_BUDGET_NANOS = 20_000_000L;

    /**
     * Line-of-sight aim height above the train centre. The corridor is a carriage-width slot cut
     * into the terrain, open to the sky only where the surface sits at or below the bed, so on a
     * flat stretch this point is in open air above the train.
     */
    static final double AIM_ABOVE_TRAIN = 8.0;

    /**
     * Where the surface is higher than that, the aim is lifted to this far above the slot rim —
     * the terrain top just outside the track footprint at the anchor column. A ray from a spot
     * 10–40 blocks to the side down into the slot always hits the slot wall (the surface here
     * was Y 94–110 against a train at Y 78 in the log above), so every candidate failed and the
     * search ran to exhaustion. Aiming above the rim keeps the check's purpose — reject a candidate
     * under a tree canopy or an overhang — without demanding a view into the slot.
     */
    static final double AIM_ABOVE_RIM = 2.0;

    /** Standing eye height (blocks above feet) — used for pitch math. */
    private static final double EYE_HEIGHT = 1.62;

    /** MC yaw facing +X (the train's travel direction) — used for on-train spawns. */
    private static final float FORWARD_YAW = -90.0f;

    /**
     * Player feet sit this far above the flatbed floor block top on spawn — a
     * small drop so they settle cleanly onto the deck (the centre walkway is
     * top slabs, surface at {@code trainY + 1}) rather than risk a one-tick
     * embed against it.
     */
    private static final double FLATBED_FEET_EPSILON = 0.15;

    /**
     * Max ticks to keep retrying after login. 20 TPS, so 240 ≈ 12 s — generous
     * for the train lookup, whose race resolves in 1–2 ticks; sized to clear
     * {@link #SCAN_WAIT_TICKS}.
     */
    private static final int MAX_RETRY_TICKS = 240;

    /**
     * How long since login the track scan may hold placement for chunks that are still generating.
     * Only an intro cinematic waits, and that player is behind the client's preload gate meanwhile.
     * Past this they are placed from what has loaded (the scan only picks the camera start, the body
     * always goes on the train). A dev server took about 7 s to generate what a fresh world needs.
     * Must stay below {@link #MAX_RETRY_TICKS}, so that timeout can only ever mean the train never
     * appeared.
     */
    private static final int SCAN_WAIT_TICKS = 200;

    /** Generates chunks for the track scan. Self-expiring, so no removal on placement or logout. */
    private static final TicketType<ChunkPos> JOIN_SCAN_TICKET =
        TicketType.create("dungeontrain_join_scan", Comparator.comparingLong(ChunkPos::toLong), 200);

    /** Player UUID → tick count of pending retry. Cleared on success/timeout/logout. */
    private static final Map<UUID, Integer> PENDING = new ConcurrentHashMap<>();

    /** Whether {@code player} is still waiting to be put on the train after joining. */
    public static boolean isPlacementPending(UUID player) {
        return PENDING.containsKey(player);
    }

    /** {@code player} has somewhere else to be (their tribute room): do not put them on the train. */
    public static void cancelPlacement(UUID player) {
        PENDING.remove(player);
    }

    /**
     * Pre-computed placement from {@code TrainBootstrapEvents}. Read by
     * {@code PlayerFudgeSpawnMixin} to override vanilla's
     * {@code fudgeSpawnLocation} for first-time players, and read again here
     * at first-tick {@link #tryPlace} to confirm via a no-op teleport. The
     * latter is needed because the rolling-window manager and other systems
     * may have moved the train slightly between server-start and login —
     * {@link #tryPlace}'s buffered-X recompute could otherwise drift off the
     * cached placement and cause a visible jump.
     */
    private static volatile SpawnPlacement bootstrapPlacement;

    /** Read accessor for {@code PlayerFudgeSpawnMixin}. */
    public static SpawnPlacement getBootstrapPlacement() {
        return bootstrapPlacement;
    }

    /**
     * Cached spawn placement: position, look angles, and the {@link BlockPos}
     * passed to {@link ServerLevel#setDefaultSpawnPos(BlockPos, float)}.
     * The {@code blockPos} is what the level's spawn point reflects;
     * {@code x}/{@code z} are the precise sub-block coordinates aligned to
     * {@code blockPos + 0.5} so a re-teleport doesn't shift the player.
     */
    public record SpawnPlacement(double x, int y, double z, float yaw, float pitch, BlockPos blockPos) {}

    private PlayerJoinEvents() {}

    @SubscribeEvent
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        DungeonTrainNet.sendTo(player, PrefabRegistrySyncPacket.fromRegistries());
        // Seed debug flags so the in-world Debug menu's Toggle states render
        // the correct value the first time it's opened on this client.
        DebugFlags.sendSnapshotTo(player);
        // Debug-panel access: the cached verdict first (so a granted player has the panel even with
        // the relay down), then a relay fetch to correct it. Denied for everyone by default.
        games.brennan.dungeontrain.debug.DebugAccessEvents.onPlayerLogin(player);
        // Same reason for the editor-menus mode: the client holds it in a static that outlives a
        // disconnect, so a reconnect has to be told what the server actually has for this player
        // rather than keeping whatever the last session left behind.
        DungeonTrainNet.sendTo(player, games.brennan.dungeontrain.net.EditorMenusModePacket.of(
            games.brennan.dungeontrain.editor.PartPositionMenuController.mode(player)));
        // And the editor's resident category, which gates the Track Stage Blocks creative tab.
        DungeonTrainNet.sendTo(player, games.brennan.dungeontrain.editor.EditorStampedCategoryState.packet());
        // And the X menu quick toggles (Mirror, Frame) — world-persisted, client default On for both.
        games.brennan.dungeontrain.editor.EditorQuickToggles.sendTo(player);
        // And the per-mode editor Settings (Observers, Redstone, TNT, Fluid flow, Auto fly, Mobs, each
        // with an editing and a test value) — world-persisted, so the client is told, not left guessing.
        games.brennan.dungeontrain.editor.EditorModeSettingsService.sendTo(player);
        // Somebody who quit standing in a test dimensional carriage comes back standing in it, and
        // the client assumes no session until told otherwise — without this the Back row is gone and
        // the only way out of a sealed basement is a manual /tp. The session itself is server-side
        // and outlived their absence. Sent whether or not they are on a trip: the same packet carries
        // the world's reseed-on-test switch, which the editor's toggle shows before any test is run.
        DungeonTrainNet.sendTo(player,
            games.brennan.dungeontrain.net.PortalTestSessionPacket.of(player));
        // Sync the disintegration-band geometry (per-world carriage length + train
        // flag) so the client can fade the sky/fog toward the End across the band.
        ServerLevel bandLevel = player.serverLevel().getServer().overworld();
        DungeonTrainWorldData bandData = DungeonTrainWorldData.get(bandLevel);
        // bedrockY comes off the overworld's chunk generator, which the client has no access to; it
        // bounds the sealed space portal twins stand in, and the band's block-render flip has to
        // leave that space alone. See ClientUpsideDownBand#isInTwinSpace.
        games.brennan.dungeontrain.worldgen.density.NetherBandContext bandCtx =
                games.brennan.dungeontrain.worldgen.density.NetherBandContext.current();
        boolean othersideAvailable = bandCtx != null && bandCtx.netherCoreBiomes() != null
                && bandCtx.netherCoreBiomes().hasOtherside();
        DungeonTrainNet.sendTo(player, new VoidBandSyncPacket(bandData.dims().length(), bandData.dims().width(),
                bandData.startsWithTrain(), bandData.getTrainY(), WorldFloor.bedrockY(bandLevel),
                bandData.getGenerationSeed(), othersideAvailable));
        // How far the reversed bands behind spawn have slid back (worldgen.ReverseSlide).
        DungeonTrainNet.sendTo(player, games.brennan.dungeontrain.worldgen.ReverseSlide.packetFor(bandData, player, false));
        // Reopening a saved Train Builder world: re-stamp it from what the world records it is
        // holding, so a world always comes back up as a scene its mode can explain rather than as
        // whatever the last session's blocks happened to be. No-op in every ordinary world, and in
        // a builder world created this session (BuilderSetupPacket owns that one).
        BuilderWorldSetup.reopen(bandLevel);
        // Train Builder build volumes — empty (and therefore inert) in every ordinary world. After
        // the reopen above, so the volumes describe the scene that is actually standing.
        BuilderBoundsPacket.sendTo(player, bandLevel);
        // Reopening a builder world: no setup packet fires for one that is already stamped, so this
        // is the only chance to leave the player hovering rather than dropping into the void.
        BuilderSpawn.startFlying(player);
        // If the intro cinematic will play, open the loading screen + freeze the
        // player from world-entry so they don't fall while the train settles.
        // Not for someone going straight to their tribute room from the main menu: no train awaits them.
        boolean toTributeRoom = games.brennan.dungeontrain.portal.tribute.TributeMenuVisit.awaits(player);
        if (!toTributeRoom) CinematicIntroService.armPreloadIfNeeded(player);
        // Reopening an already-built Train Builder world: replay the arrival shot over the
        // template. A freshly created one is still void at this point — BuilderSetupPacket
        // triggers that one after it stamps.
        BuilderCinematicService.queueOnJoin(player);
        // Re-assert any open book-upload pause (BookUploadSuspensions) so a reconnect mid-window
        // doesn't hand the player back a working Sign button. Cleared when there is none, since the
        // client keeps its own copy across worlds.
        long suspendedFor = BookUploadSuspensions.remainingSec(player.getUUID());
        DungeonTrainNet.sendTo(player, suspendedFor > 0
                ? BookSuspensionSyncPacket.of(suspendedFor, 0)
                : BookSuspensionSyncPacket.cleared());
        // Whether the Reply button exists: only once this player has written a book, in any life.
        games.brennan.dungeontrain.narrative.reply.ReplyUnlock.sync(player);
        // Only queue the train-placement retry loop in worlds that actually have a train.
        // Otherwise every join to an editor or builder world burns MAX_RETRY_TICKS (5 s) of
        // per-tick lookups that can never succeed, and ends in a timeout log that reads like
        // a failure rather than "this world has no train by design".
        if (bandData.startsWithTrain() && !toTributeRoom) {
            PENDING.put(player.getUUID(), 0);
        }
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PENDING.remove(player.getUUID());
            CinematicIntroService.forget(player.getUUID());
            BuilderCinematicService.forget(player.getUUID());
            EditorWelcome.forget(player.getUUID());
            DevMessageConsent.forget(player.getUUID());
            NetworkConsentMirror.forget(player.getUUID());
            PoliticalFilterMirror.forget(player.getUUID());
            ReadingLanguagesMirror.forget(player.getUUID());
            games.brennan.dungeontrain.discord.WorldInfoReporter.onLeave(player); // reads the mode, so before it goes
            ContentModeMirror.forget(player.getUUID());
            BookAuthorChatMirror.forget(player.getUUID());
            PetProtectionMirror.forget(player.getUUID());
            TrainCrawlMirror.forget(player.getUUID());
            SharedBookReadMirror.forget(player.getUUID());
            // Which library they were last told about. Dropped so somebody who logs out inside a
            // locked room is greeted again when they come back — the line is the only thing that
            // says whose books these are, and a rejoin is exactly when it is worth repeating.
            games.brennan.dungeontrain.narrative.PortalLibraryGreeter.forget(player.getUUID());
            // Same for the builder line: a rejoin inside a credited room is worth repeating it.
            games.brennan.dungeontrain.narrative.PortalBuilderGreeter.forget(player.getUUID());
        }
    }

    /**
     * Once-per-server-tick processor for the pending-login queue. Anchored
     * on the overworld tick so we don't double-process across multiple
     * dimensions (placement is dimension-agnostic — it redirects to the
     * starting dimension).
     */
    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (level.dimension() != Level.OVERWORLD) return;

        MinecraftServer server = level.getServer();
        // Expire spawn-cinematic invulnerability windows — must run even when
        // no players are queued for placement.
        CinematicIntroService.tick(server);
        // Fire any Train Builder arrival shot whose post-login delay has elapsed.
        BuilderCinematicService.tick(server);
        // Deliver any editor welcome whose 2.2s post-entry delay has elapsed.
        EditorWelcome.tick(server);

        if (PENDING.isEmpty()) return;
        Iterator<Map.Entry<UUID, Integer>> it = PENDING.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Integer> entry = it.next();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null) {
                it.remove();
                continue;
            }
            if (tryPlace(player, entry.getValue())) {
                it.remove();
                continue;
            }
            int ticks = entry.getValue() + 1;
            if (ticks >= MAX_RETRY_TICKS) {
                LOGGER.warn("[DungeonTrain] Login spawn placement timed out for {} after {} ticks — train never appeared",
                    player.getName().getString(), MAX_RETRY_TICKS);
                it.remove();
            } else {
                entry.setValue(ticks);
            }
        }
    }

    /**
     * Try to place {@code player}. Returns {@code true} if a placement
     * decision was made (success or skip-no-recovery), {@code false} if
     * the train wasn't resolvable yet, or the chunks along the track are
     * still generating, and we should retry next tick.
     *
     * @param ticksWaited how many ticks this player has been queued
     */
    private static boolean tryPlace(ServerPlayer player, int ticksWaited) {
        if (!(player.level() instanceof ServerLevel currentLevel)) return true;

        ServerLevel overworld = currentLevel.getServer().overworld();
        DungeonTrainWorldData data = DungeonTrainWorldData.get(overworld);
        StartingDimension startingDim = data.startingDimension();
        ServerLevel trainLevel = currentLevel.getServer().getLevel(startingDim.levelKey());
        if (trainLevel == null) {
            LOGGER.warn("[DungeonTrain] Starting dimension {} not loaded — skipping teleport for {}",
                startingDim, player.getName().getString());
            return true;
        }

        // We now place the body ON the live train (a flatbed deck), not at the
        // ground bootstrap pose. The first-time PlayerFudgeSpawnMixin still puts
        // the client at the ground pose pre-JOIN (no origin flash); the body's
        // teleport onto the moving train then happens under the detached
        // cinematic camera and is invisible. So no cached no-op fast path — we
        // always wait for the live train and recompute from it.
        ManagedShip trainShip = findTrain(trainLevel);
        if (trainShip == null) return false; // no settled train group yet — retry next tick

        TrainTransformProvider provider =
            (TrainTransformProvider) trainShip.getKinematicDriver();
        Vector3d trainCenter = resolveTrainCenter(provider);
        if (trainCenter == null) return false; // baseline not captured yet — retry next tick

        TrackGeometry g = TrackGeometry.from(data.dims(), data.getTrainY());
        TunnelGeometry tg = TunnelGeometry.from(g);

        int trainX = (int) Math.floor(trainCenter.x);

        // Try to find an X with X_BUFFER non-tunnel columns on each side.
        // If found, use it as BOTH the spawn anchor and the look target so
        // the player is spawned well past any tunnel mouth. If not found,
        // fall back to the first non-tunnel X (so the player spawns near a
        // visible stretch of track rather than on top of the buried train).
        boolean syncGen = DungeonTrainConfig.isSpawnSearchSyncGenEnabled();
        BufferedColumnScan.ChunkReady ready = cx -> ensureSearchChunk(trainLevel, cx << 4, tg.centerZ(), syncGen);
        BufferedColumnScan.ColumnBuried buried = x -> TunnelGenerator.isColumnUnderground(trainLevel, x, tg);
        // The scan result only feeds the intro's camera start, so a returning player never waits for
        // it or asks for chunks.
        boolean cinematic = CinematicIntroService.shouldPlay(player);
        BufferedColumnScan.Result scan = cinematic
            ? BufferedColumnScan.scan(trainX, X_BUFFER, MAX_ABOVEGROUND_SCAN, ready, buried)
            : new BufferedColumnScan.None();
        if (scan instanceof BufferedColumnScan.Pending pending) {
            if (ticksWaited < SCAN_WAIT_TICKS) {
                requestScanChunks(trainLevel, pending, tg.centerZ() >> 4);
                return false;
            }
            LOGGER.info("[DungeonTrain] Login spawn scan for {} still waiting on {} chunk(s) after {} ticks, placing from loaded chunks",
                player.getName().getString(), pending.chunkXs().size(), ticksWaited);
        }

        boolean haveBuffered = scan instanceof BufferedColumnScan.Found;
        int bufferedX = scan instanceof BufferedColumnScan.Found found ? found.x() : Integer.MIN_VALUE;
        int lookX = haveBuffered ? bufferedX
            : BufferedColumnScan.firstClearReadyColumn(trainX, MAX_ABOVEGROUND_SCAN, ready, buried);
        int anchorX = haveBuffered ? bufferedX : lookX;

        // Camera start may sit over water (it's just a camera viewpoint).
        PlayerTarget target = pickPlayerTarget(trainLevel, anchorX, g, tg, trainCenter, /*allowWater*/ true);
        Vec3 referencePoint = new Vec3(lookX + 0.5, g.bedY() + 1.5, g.trackCenterZ() + 0.5);

        // Compute yaw/pitch explicitly from (target → referencePoint) and
        // pass them straight to teleportTo. Avoids the post-teleport
        // rotation race a separate lookAt() call would create.
        double dx = referencePoint.x - target.px;
        double dy = referencePoint.y - (target.py + EYE_HEIGHT);
        double dz = referencePoint.z - target.pz;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.toDegrees(-Math.atan2(dy, horizontal));

        // (target, yaw, pitch) is the OLD ground spawn pose — reused as the
        // cinematic CAMERA START, not the body position. The body spawns on a
        // flatbed deck of the live train; the detached camera hides the move.
        SpawnPlacement groundPose = new SpawnPlacement(
            target.px, target.py, target.pz, yaw, pitch,
            new BlockPos(Mth.floor(target.px), target.py, Mth.floor(target.pz)));
        // A player woken from a nap lands on the pad nearest where they napped (the seed train was
        // spawned there, NapWake), not on the train's front.
        // A player who left this world from a carriage goes back to it (or into the body they left
        // there), which may mean waiting for that carriage to come back from storage. Asked before
        // the nap spot is taken, since taking it is one-shot.
        RejoinPlacement.Result rejoin = RejoinPlacement.resolve(player, data, ticksWaited, FORWARD_YAW);
        if (rejoin.kind() == RejoinPlacement.Kind.WAIT) return false;
        Double napX = NapWake.takePlacementX(player.getUUID());
        FlatbedTarget flat = napX == null ? null : findNearestFlatbedTarget(trainLevel, data, napX);
        ServerLevel landLevel = trainLevel;
        float landYaw = FORWARD_YAW;
        if (flat == null && rejoin.kind() == RejoinPlacement.Kind.TARGET) {
            flat = rejoin.target();
            landLevel = rejoin.level();
            landYaw = rejoin.yaw();
        }
        // Anyone else joining a train others are riding lands beside the one who has travelled least.
        if (flat == null) flat = RejoinPlacement.besideParty(player, trainLevel, data);
        if (flat == null) flat = computeFlatbedTarget(provider, data, trainCenter);

        // Face along travel (+X) — this is the view restored when the cinematic
        // releases control.
        player.teleportTo(landLevel, flat.x(), flat.y(), flat.z(), landYaw, 0.0f);
        LeftBodyEvents.settleReturn(player);

        // Tell the client to hold the player on the deck for a window. The
        // server can stall for seconds at spawn (eager-fill appender) while the
        // client keeps ticking and free-falls the local player off the just-
        // teleported deck onto the world bed under the train. The local player's
        // movement is client-authoritative, so the hold must run client-side.
        DungeonTrainNet.sendTo(player, new SpawnDeckHoldPacket(
            data.getTrainY() + 1.0, SpawnDeckHoldPacket.DEFAULT_HOLD_TICKS));

        LOGGER.info("[DungeonTrain] Login spawn for {}: onTrain=({}, {}, {}) camStart=({}, {}, {}) yaw={} pitch={} cinematic={} trainCenter=({}, {}, {}) anchorX={} lookX={} buffered={} waitedTicks={}",
            player.getName().getString(),
            String.format("%.1f", flat.x()), String.format("%.1f", flat.y()), String.format("%.1f", flat.z()),
            String.format("%.1f", target.px), target.py, String.format("%.1f", target.pz),
            String.format("%.1f", yaw), String.format("%.1f", pitch), cinematic,
            String.format("%.1f", trainCenter.x), String.format("%.1f", trainCenter.y), String.format("%.1f", trainCenter.z),
            anchorX, lookX, haveBuffered, ticksWaited);

        if (cinematic) {
            // Join intro: let the client hold the cinematic behind a loading
            // screen until the terrain around the shot has streamed in.
            CinematicIntroService.play(player, groundPose, true);
        }
        return true;
    }

    /**
     * Resolve the train's world-space centre from the kinematic driver's
     * {@code canonicalPos}. Returns {@code null} when the driver has not yet
     * captured its spawn baseline (first physics tick pending).
     *
     * <p>There is no safe placeholder for the flatbed-deck maths: an assumed
     * centre (e.g. world origin) lands the player tens of blocks off the real
     * deck, into an open-air column or wedged in the slab. So callers must
     * retry (login) or fall back to the ground pose (respawn) rather than place
     * at a guessed centre. {@link #findTrain} already filters to settled
     * groups, so in practice this only returns {@code null} defensively.</p>
     */
    private static Vector3d resolveTrainCenter(TrainTransformProvider provider) {
        if (provider == null) return null;
        Vector3dc canonical = provider.getCanonicalPos();
        if (canonical == null) return null;
        return new Vector3d(canonical.x(), canonical.y(), canonical.z());
    }

    /** Ask for each listed chunk on the track row to generate, without waiting for any of them. */
    private static void requestScanChunks(ServerLevel level, BufferedColumnScan.Pending pending, int chunkZ) {
        for (int cx : pending.chunkXs()) {
            ChunkPos pos = new ChunkPos(cx, chunkZ);
            level.getChunkSource().addRegionTicket(JOIN_SCAN_TICKET, pos, 0, pos);
        }
    }

    /**
     * The blocking form of the login scan's {@link BufferedColumnScan} walk, for callers that must
     * return a pose in the same call (world bootstrap, respawn, cinematic replay). Force-generates
     * each chunk it reads, and returns {@link Integer#MIN_VALUE} if no buffered window exists in
     * {@link #MAX_ABOVEGROUND_SCAN} blocks in either direction.
     */
    private static int findBufferedReferenceX(
        ServerLevel level, int originX, TunnelGeometry tg
    ) {
        int chunkZ = tg.centerZ() >> 4;
        BufferedColumnScan.Result scan = BufferedColumnScan.scan(originX, X_BUFFER, MAX_ABOVEGROUND_SCAN,
            cx -> {
                WorldgenForceGuard.forceChunk(level, cx, chunkZ);
                return true;
            },
            x -> TunnelGenerator.isColumnUnderground(level, x, tg));
        return scan instanceof BufferedColumnScan.Found found ? found.x() : Integer.MIN_VALUE;
    }

    /**
     * Walk +X from {@code originX} until the first non-tunnel column.
     * Falls back to −X if +X stays buried for {@link #MAX_ABOVEGROUND_SCAN}
     * blocks. Returns {@code originX} if both directions are buried.
     * Used as the look-direction fallback when no buffered window exists.
     */
    private static int findAboveGroundReferenceX(
        ServerLevel level, int originX, TunnelGeometry tg
    ) {
        WorldgenForceGuard.forceChunk(level, originX >> 4, tg.centerZ() >> 4);
        if (!TunnelGenerator.isColumnUnderground(level, originX, tg)) return originX;
        for (int dx = 1; dx <= MAX_ABOVEGROUND_SCAN; dx++) {
            int forward = originX + dx;
            WorldgenForceGuard.forceChunk(level, forward >> 4, tg.centerZ() >> 4);
            if (!TunnelGenerator.isColumnUnderground(level, forward, tg)) return forward;
        }
        for (int dx = 1; dx <= MAX_ABOVEGROUND_SCAN; dx++) {
            int backward = originX - dx;
            WorldgenForceGuard.forceChunk(level, backward >> 4, tg.centerZ() >> 4);
            if (!TunnelGenerator.isColumnUnderground(level, backward, tg)) return backward;
        }
        return originX;
    }

    /**
     * Resolve the carriage group to spawn the player on: the FRONTMOST group
     * (highest {@link TrainTransformProvider#getGroupHighestPIdx()}) whose
     * kinematic baseline has been captured ({@code getCanonicalPos() != null}).
     *
     * <p>Two reasons to pick the frontmost <em>settled</em> group rather than
     * whatever {@code Shipyards.findAll()} happens to yield first:</p>
     * <ul>
     *   <li><b>Frontmost</b> — the player lands on the very front deck of the
     *       train, consistent with the {@code -90°} (+X travel) spawn yaw. A
     *       hash-ordered {@code findAll()} would otherwise drop them on an
     *       arbitrary mid-train seam.</li>
     *   <li><b>Settled</b> — a group only has a real world-space centre once its
     *       first physics tick captures {@code canonicalPos} (see
     *       {@link TrainTransformProvider#nextTransform}). Skipping unsettled
     *       groups guarantees {@link #resolveTrainCenter} returns a true centre
     *       instead of {@code null}, which is what previously fell back to a
     *       placeholder origin and dropped players under the train / into the
     *       deck slab.</li>
     * </ul>
     *
     * <p>Returns {@code null} when no group has settled yet — callers retry next
     * tick (login) or fall back to the ground pose (respawn).</p>
     */
    private static ManagedShip findTrain(ServerLevel level) {
        ManagedShip lead = null;
        int leadPIdx = Integer.MIN_VALUE;
        for (ManagedShip ship : Shipyards.of(level).findAll()) {
            if (ship.getKinematicDriver() instanceof TrainTransformProvider provider
                && provider.getCanonicalPos() != null
                && provider.getGroupHighestPIdx() > leadPIdx) {
                leadPIdx = provider.getGroupHighestPIdx();
                lead = ship;
            }
        }
        return lead;
    }

    /** A world-space spot to stand the player on the train (flatbed deck top). */
    public record FlatbedTarget(double x, double y, double z) {}

    /**
     * Compute a flatbed-deck spawn spot from a resolved train group.
     *
     * <p>Each carriage group's sub-level is laid out
     * {@code [BACK pad | groupSize × carriage | FRONT pad]} spanning
     * {@code groupSize·length + 2·halfPadLen} blocks along X, centred on the
     * sub-level AABB centre ({@code center}, i.e. the driver's canonical
     * position). The FRONT (+X) {@code halfPadLen} blocks are an open flatbed
     * deck; its centre X is {@code center.x + stride/2 − halfPad/2}. The deck
     * floor sits at {@code trainY} (carriage floor), so feet go just above it
     * at {@code trainY + 1}. Z is the track centre — the corridor middle.</p>
     */
    private static FlatbedTarget computeFlatbedTarget(
        TrainTransformProvider provider, DungeonTrainWorldData data, Vector3d center
    ) {
        CarriageDims dims = data.dims();
        int trainY = data.getTrainY();
        int halfPad = CarriagePlacer.halfPadLen(dims);
        int stride = provider.getGroupSize() * dims.length() + 2 * halfPad;
        double frontPadCenterX = center.x + stride / 2.0 - halfPad / 2.0;
        TrackGeometry g = TrackGeometry.from(dims, trainY);
        return new FlatbedTarget(
            frontPadCenterX,
            trainY + 1 + FLATBED_FEET_EPSILON,
            g.trackCenterZ() + 0.5);
    }

    /**
     * Resolve the train in {@code trainLevel} and compute a flatbed-deck spawn
     * spot, or {@code null} if no train has bound yet. Shared with
     * {@link RespawnDimensionEvents} so respawns also land on the train.
     */
    public static FlatbedTarget findFlatbedTarget(ServerLevel trainLevel, DungeonTrainWorldData data) {
        ManagedShip ship = findTrain(trainLevel);
        if (ship == null) return null;
        TrainTransformProvider provider = (TrainTransformProvider) ship.getKinematicDriver();
        Vector3d center = resolveTrainCenter(provider);
        if (center == null) return null;
        return computeFlatbedTarget(provider, data, center);
    }

    /**
     * Resolve the flatbed pad nearest an arbitrary world X, scanning every
     * settled group in {@code trainLevel} rather than just the frontmost one.
     * Each group offers two pads (front and back — see {@link #computeFlatbedTarget}),
     * so this checks both and keeps whichever single pad across the whole train
     * minimises {@code |padX - targetX|}. Used by {@code /dtp} so a teleport to
     * an arbitrary X lands on the closest open deck instead of requiring the
     * destination to already be the train's front.
     *
     * <p>Returns {@code null} if no group has settled yet (caller should retry
     * next tick, same as {@link #findFlatbedTarget}).</p>
     */
    public static FlatbedTarget findNearestFlatbedTarget(
        ServerLevel trainLevel, DungeonTrainWorldData data, double targetX
    ) {
        CarriageDims dims = data.dims();
        int trainY = data.getTrainY();
        int halfPad = CarriagePlacer.halfPadLen(dims);
        TrackGeometry g = TrackGeometry.from(dims, trainY);

        double bestPadX = Double.NaN;
        double bestDist = Double.POSITIVE_INFINITY;
        for (Trains.Carriage carriage : Trains.allCarriages(trainLevel)) {
            Vector3d center = resolveTrainCenter(carriage.provider());
            if (center == null) continue; // unsettled group — skip, matches findTrain's guard

            int stride = carriage.provider().getGroupSize() * dims.length() + 2 * halfPad;
            double frontPadX = center.x + stride / 2.0 - halfPad / 2.0;
            double backPadX = center.x - stride / 2.0 + halfPad / 2.0;
            double frontDist = Math.abs(frontPadX - targetX);
            double backDist = Math.abs(backPadX - targetX);
            if (frontDist < bestDist) {
                bestDist = frontDist;
                bestPadX = frontPadX;
            }
            if (backDist < bestDist) {
                bestDist = backDist;
                bestPadX = backPadX;
            }
        }
        if (Double.isNaN(bestPadX)) return null; // no settled group yet

        return new FlatbedTarget(
            bestPadX,
            trainY + 1 + FLATBED_FEET_EPSILON,
            g.trackCenterZ() + 0.5);
    }

    /**
     * Like {@link #findNearestFlatbedTarget(ServerLevel, DungeonTrainWorldData, double)}, but for a
     * player who must stay on the train after landing: only FRONT pads, and none in a group
     * {@code skipGroup} rejects (by anchor pIdx).
     *
     * <p>Front pads only because the train moves +X, so a player standing on a pad drifts backward
     * relative to it: off a front pad that is onto the group's own carriages, off a back pad it is
     * into the group behind. {@code /dtp} skips portal groups — on a seed whose first eligible
     * portal group is group 0, every reseeded train carries a portal at the target X, and landing
     * beside it swapped the player straight into the portal room (issue #2133).</p>
     *
     * <p>Returns {@code null} until a qualifying group has settled — callers retry next tick.</p>
     */
    public static FlatbedTarget findNearestFrontPadTarget(
        ServerLevel trainLevel, DungeonTrainWorldData data, double targetX, IntPredicate skipGroup
    ) {
        CarriageDims dims = data.dims();
        int trainY = data.getTrainY();
        int halfPad = CarriagePlacer.halfPadLen(dims);
        TrackGeometry g = TrackGeometry.from(dims, trainY);

        double bestPadX = Double.NaN;
        double bestDist = Double.POSITIVE_INFINITY;
        for (Trains.Carriage carriage : Trains.allCarriages(trainLevel)) {
            if (skipGroup.test(carriage.provider().getPIdx())) continue;
            Vector3d center = resolveTrainCenter(carriage.provider());
            if (center == null) continue; // unsettled group — skip, matches findTrain's guard

            int stride = carriage.provider().getGroupSize() * dims.length() + 2 * halfPad;
            double frontPadX = center.x + stride / 2.0 - halfPad / 2.0;
            double dist = Math.abs(frontPadX - targetX);
            if (dist < bestDist) {
                bestDist = dist;
                bestPadX = frontPadX;
            }
        }
        if (Double.isNaN(bestPadX)) return null; // no qualifying settled group yet

        return new FlatbedTarget(
            bestPadX,
            trainY + 1 + FLATBED_FEET_EPSILON,
            g.trackCenterZ() + 0.5);
    }

    /**
     * Pick a spawn position with a verified line of sight to the train.
     *
     * <p>Strategy:</p>
     * <ol>
     *   <li>Try the original anchor (random jitter + perpendicular walk,
     *       both gated on {@link #hasLineOfSight}).</li>
     *   <li>If no LOS-clear candidate exists at that anchor, slide the
     *       anchor along the track in both directions by stride
     *       {@code 2 * X_JITTER_MAX} (so the random ranges don't overlap)
     *       and retry. Tunnel-buried X columns are skipped. Camera
     *       direction still points back toward the train, so the player
     *       just ends up further down the tracks looking at the train.</li>
     *   <li>Last resort: spawn on top of the train — guarantees LOS
     *       (player is literally on the train) and avoids landing on
     *       rails or in water.</li>
     * </ol>
     */
    private static PlayerTarget pickPlayerTarget(
        ServerLevel level, int anchorX, TrackGeometry g, TunnelGeometry tg,
        Vector3d trainCenter, boolean allowWater
    ) {
        RandomSource rand = level.getRandom();
        long startNanos = System.nanoTime();
        boolean syncGen = DungeonTrainConfig.isSpawnSearchSyncGenEnabled();

        // Aim point: in the open air above the train, lifted above the slot rim where the
        // terrain is higher than the bed (see AIM_ABOVE_TRAIN / AIM_ABOVE_RIM). If the ray
        // from a candidate hits something it's a genuine overhead obstruction (tree canopy,
        // overhanging cliff), not the corridor wall.
        Vec3 trainAim = new Vec3(trainCenter.x, aimYAt(level, anchorX, g, trainCenter.y, syncGen), trainCenter.z);

        // Phase A — original anchor.
        PlayerTarget r = tryFindLOSClearSpawn(level, anchorX, g, trainAim, rand, allowWater, syncGen);
        if (r != null) return r;

        // Phase B — slide the anchor along the track in both directions.
        // 2 * X_JITTER_MAX stride so each slide explores a fresh X region.
        // Anchors whose chunk isn't loaded are skipped rather than generated
        // (the player's view distance is the useful search area), and the
        // whole slide stops at SPAWN_SEARCH_BUDGET_NANOS. The aim for a slid
        // anchor is above that anchor, not the train: the check exists to
        // reject overhead obstructions, not to prove the train is visible
        // from 300 blocks down the line.
        int stride = (int) (2.0 * X_JITTER_MAX);
        int anchorsTried = 0;
        boolean budgetHit = false;
        slide:
        for (int step = stride; step <= MAX_X_SLIDE; step += stride) {
            for (int dir : new int[] {+1, -1}) {
                if (spawnSearchExpired(startNanos, System.nanoTime())) {
                    budgetHit = true;
                    break slide;
                }
                int newAnchor = anchorX + dir * step;
                if (!ensureSearchChunk(level, newAnchor, tg.centerZ(), syncGen)) continue;
                if (TunnelGenerator.isColumnUnderground(level, newAnchor, tg)) continue;
                anchorsTried++;
                Vec3 slideAim = new Vec3(newAnchor + 0.5,
                    aimYAt(level, newAnchor, g, trainCenter.y, syncGen), trainCenter.z);
                r = tryFindLOSClearSpawn(level, newAnchor, g, slideAim, rand, allowWater, syncGen);
                if (r != null) {
                    LOGGER.info("[DungeonTrain] X-slide found LOS-clear anchor at X={} (slid {} from original X={}, {} ms)",
                        newAnchor, dir * step, anchorX, (System.nanoTime() - startNanos) / 1_000_000L);
                    return r;
                }
            }
        }

        // Phase C — true last resort: spawn on top of the train so the
        // player neither drowns nor lands on the rails, and LOS to the
        // train is trivially satisfied (they're on it).
        int tx = Mth.floor(trainCenter.x);
        int ty = (int) Math.ceil(trainCenter.y) + 8;
        int tz = Mth.floor(trainCenter.z);
        LOGGER.warn("[DungeonTrain] pickPlayerTarget {} (X-slide ±{}, {} loaded anchor(s) tried, {} ms, syncGen={}) — last-resort spawn above train at ({}, {}, {})",
            budgetHit ? "hit its time budget" : "exhausted", MAX_X_SLIDE, anchorsTried,
            (System.nanoTime() - startNanos) / 1_000_000L, syncGen, tx, ty, tz);
        return new PlayerTarget(tx + 0.5, ty, tz + 0.5);
    }

    /**
     * Run the random + perpendicular-walk search at a single anchor X.
     * Returns the first candidate that passes both {@link #isSafePlayerPos}
     * and {@link #hasLineOfSight} to {@code trainAim}, or {@code null} if
     * no candidate within {@link #MAX_FALLBACK_PERP} satisfies both.
     * Candidates in unloaded chunks are skipped (see {@link #ensureSearchChunk}).
     */
    private static PlayerTarget tryFindLOSClearSpawn(
        ServerLevel level, int anchorX, TrackGeometry g,
        Vec3 trainAim, RandomSource rand, boolean allowWater, boolean syncGen
    ) {
        double centerZ = g.trackCenterZ() + 0.5;
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            double xOffset = (rand.nextDouble() * 2.0 - 1.0) * X_JITTER_MAX;
            double sideSign = rand.nextBoolean() ? 1.0 : -1.0;
            double perpDist = PERP_MIN + rand.nextDouble() * (PERP_MAX - PERP_MIN);
            double zOffset = sideSign * perpDist;

            int bx = Mth.floor(anchorX + 0.5 + xOffset);
            int bz = Mth.floor(centerZ + zOffset);
            if (!ensureSearchChunk(level, bx, bz, syncGen)) continue;

            int groundY = findGroundY(level, bx, bz, allowWater);
            int playerY = groundY + 1;
            if (!isSafePlayerPos(level, bx, playerY, bz, allowWater)) continue;
            if (!hasLineOfSight(level, bx + 0.5, playerY + EYE_HEIGHT, bz + 0.5,
                                trainAim.x, trainAim.y, trainAim.z)) continue;
            return new PlayerTarget(bx + 0.5, playerY, bz + 0.5);
        }

        for (int perpDist = (int) PERP_MIN; perpDist <= MAX_FALLBACK_PERP; perpDist++) {
            for (int sign : new int[] {+1, -1}) {
                int bz = Mth.floor(centerZ + sign * perpDist);
                if (!ensureSearchChunk(level, anchorX, bz, syncGen)) continue;
                int gy = findGroundY(level, anchorX, bz, allowWater);
                int py = gy + 1;
                if (!isSafePlayerPos(level, anchorX, py, bz, allowWater)) continue;
                if (!hasLineOfSight(level, anchorX + 0.5, py + EYE_HEIGHT, bz + 0.5,
                                    trainAim.x, trainAim.y, trainAim.z)) continue;
                return new PlayerTarget(anchorX + 0.5, py, bz + 0.5);
            }
        }

        return null;
    }

    /**
     * Make the chunk holding block column {@code (bx, bz)} readable for the search, or say it
     * isn't. By default this is a non-blocking {@code getChunkNow} check — an unloaded chunk is
     * simply not a candidate, because every {@code getBlockState} the search would then do on a
     * {@link ServerLevel} is a synchronous chunk load on the server thread, and that is what held
     * the server for 61 s in the 28 Sep 2026 player log. With the {@code spawnSearchSyncGen}
     * server config on, the pre-fix behaviour (force to FULL under the Sable re-entry guard) is
     * restored for worlds that want it.
     */
    private static boolean ensureSearchChunk(ServerLevel level, int bx, int bz, boolean syncGen) {
        if (syncGen) {
            WorldgenForceGuard.forceChunk(level, bx >> 4, bz >> 4);
            return true;
        }
        return level.getChunkSource().getChunkNow(bx >> 4, bz >> 4) != null;
    }

    /** Whether the search has spent its {@link #SPAWN_SEARCH_BUDGET_NANOS}. Pure — unit-tested. */
    static boolean spawnSearchExpired(long startNanos, long nowNanos) {
        return nowNanos - startNanos >= SPAWN_SEARCH_BUDGET_NANOS;
    }

    /**
     * Aim Y for the line-of-sight check at anchor column {@code x}: the terrain top just outside
     * the track footprint on either side (the slot rim), or the plain above-train height where
     * the surface is at or below it. A side whose chunk isn't loaded is left out of the rim.
     */
    private static double aimYAt(ServerLevel level, int x, TrackGeometry g, double trainCenterY, boolean syncGen) {
        int rimY = Integer.MIN_VALUE;
        for (int z : new int[] {g.trackZMin() - 1, g.trackZMax() + 1}) {
            if (!ensureSearchChunk(level, x, z, syncGen)) continue;
            rimY = Math.max(rimY, findGroundY(level, x, z, /*allowWater*/ false));
        }
        return aimYFor(trainCenterY, rimY);
    }

    /**
     * Pure core of {@link #aimYAt}: {@code trainCenterY + AIM_ABOVE_TRAIN}, lifted to
     * {@code rimY + AIM_ABOVE_RIM} when the rim is higher. {@code Integer.MIN_VALUE} means no rim
     * could be read. Unit-tested.
     */
    static double aimYFor(double trainCenterY, int rimY) {
        double base = trainCenterY + AIM_ABOVE_TRAIN;
        if (rimY == Integer.MIN_VALUE) return base;
        return Math.max(base, rimY + AIM_ABOVE_RIM);
    }

    /**
     * Every chunk the horizontal projection of the segment {@code (fromX, fromZ) → (toX, toZ)}
     * passes through, as {@link ChunkPos#asLong} keys — a 2-D grid walk on 16-block cells. A
     * boundary crossed exactly at a corner adds the corner's side chunk too (conservative: the
     * caller only uses this to refuse a ray, never to permit one). Pure — unit-tested.
     */
    static Set<Long> chunksAlongRay(double fromX, double fromZ, double toX, double toZ) {
        Set<Long> out = new HashSet<>();
        int cx = Mth.floor(fromX) >> 4;
        int cz = Mth.floor(fromZ) >> 4;
        int endCx = Mth.floor(toX) >> 4;
        int endCz = Mth.floor(toZ) >> 4;
        out.add(ChunkPos.asLong(cx, cz));
        double dx = toX - fromX;
        double dz = toZ - fromZ;
        int stepX = dx > 0 ? 1 : (dx < 0 ? -1 : 0);
        int stepZ = dz > 0 ? 1 : (dz < 0 ? -1 : 0);
        double tMaxX = stepX == 0 ? Double.POSITIVE_INFINITY
            : ((stepX > 0 ? (cx + 1) * 16.0 : cx * 16.0) - fromX) / dx;
        double tMaxZ = stepZ == 0 ? Double.POSITIVE_INFINITY
            : ((stepZ > 0 ? (cz + 1) * 16.0 : cz * 16.0) - fromZ) / dz;
        double tDeltaX = stepX == 0 ? Double.POSITIVE_INFINITY : 16.0 / Math.abs(dx);
        double tDeltaZ = stepZ == 0 ? Double.POSITIVE_INFINITY : 16.0 / Math.abs(dz);
        int guard = 0;
        while ((cx != endCx || cz != endCz) && guard++ < 4096) {
            if (tMaxX < tMaxZ) {
                cx += stepX;
                tMaxX += tDeltaX;
            } else {
                cz += stepZ;
                tMaxZ += tDeltaZ;
            }
            out.add(ChunkPos.asLong(cx, cz));
        }
        return out;
    }

    /** True when every chunk under the ray is loaded, so {@code level.clip} cannot sync-load one. */
    private static boolean rayChunksLoaded(ServerLevel level, double fromX, double fromZ, double toX, double toZ) {
        for (long key : chunksAlongRay(fromX, fromZ, toX, toZ)) {
            if (level.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key)) == null) return false;
        }
        return true;
    }

    /**
     * Compute a player spawn placement next to the train in {@code trainLevel}.
     * Pure: does not touch {@link #bootstrapPlacement} or emit log lines.
     * Uses {@code trainOrigin} (= {@code (0, trainY, trackCenterZ)}) as the
     * trainCenter — the train is freshly spawned at this point and hasn't
     * had a chance to move.
     *
     * <p>Callers that need the placement for the world bootstrap (first
     * login → mixin fudge) should call
     * {@link #computeAndCacheBootstrapPlacement} instead, which delegates
     * here and then sets the cache field. Respawn handlers reusing the same
     * placement maths must call this pure version so they don't corrupt the
     * cached value the mixin reads for first-time players.</p>
     */
    public static SpawnPlacement computeBootstrapPlacement(
        ServerLevel trainLevel, CarriageDims dims, int trainY
    ) {
        return computeBootstrapPlacement(trainLevel, dims, trainY, 0);
    }

    /**
     * {@link #computeBootstrapPlacement(ServerLevel, CarriageDims, int)} for a seed train spawned at
     * {@code originX} rather than the origin: a run woken from a nap starts where the nap was taken
     * ({@code nap/NapWake}).
     */
    public static SpawnPlacement computeBootstrapPlacement(
        ServerLevel trainLevel, CarriageDims dims, int trainY, int originX
    ) {
        // Bootstrap: the train is freshly spawned at its origin and hasn't moved yet,
        // so the trainCenter is (originX, trainY, trackCenterZ). Real body placement
        // (world default spawn / fudge / respawn): never water.
        Vector3d trainCenter = new Vector3d(
            originX, trainY, TrackGeometry.from(dims, trainY).trackCenterZ() + 0.5);
        return computeGroundPoseAt(trainLevel, dims, trainY, trainCenter, /*allowWater*/ false);
    }

    /**
     * Random nearby ground pose facing the train at the given (already-resolved)
     * {@code trainCenter}: scans for a line-of-sight-clear spawn column near the track
     * (via {@link #pickPlayerTarget}) and aims it back at a reference point on the train.
     * Shared by {@link #computeBootstrapPlacement} (origin trainCenter) and the on-demand
     * cinematic replay ({@link #computeReplaySpawnPose}, live trainCenter).
     *
     * @param allowWater camera-only starts may sit over water; real body placements must not.
     */
    private static SpawnPlacement computeGroundPoseAt(
        ServerLevel trainLevel, CarriageDims dims, int trainY, Vector3d trainCenter, boolean allowWater
    ) {
        TrackGeometry g = TrackGeometry.from(dims, trainY);
        TunnelGeometry tg = TunnelGeometry.from(g);
        int trainX = (int) Math.floor(trainCenter.x);

        int bufferedX = findBufferedReferenceX(trainLevel, trainX, tg);
        boolean haveBuffered = bufferedX != Integer.MIN_VALUE;
        int lookX = haveBuffered ? bufferedX : findAboveGroundReferenceX(trainLevel, trainX, tg);
        int anchorX = haveBuffered ? bufferedX : lookX;

        PlayerTarget pt = pickPlayerTarget(trainLevel, anchorX, g, tg, trainCenter, allowWater);
        Vec3 referencePoint = new Vec3(lookX + 0.5, g.bedY() + 1.5, g.trackCenterZ() + 0.5);

        double dx = referencePoint.x - pt.px;
        double dy = referencePoint.y - (pt.py + EYE_HEIGHT);
        double dz = referencePoint.z - pt.pz;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.toDegrees(-Math.atan2(dy, horizontal));

        BlockPos blockPos = new BlockPos(Mth.floor(pt.px), pt.py, Mth.floor(pt.pz));
        return new SpawnPlacement(pt.px, pt.py, pt.pz, yaw, pitch, blockPos);
    }

    /**
     * Spawn-style (random nearby ground) camera-start pose for an on-demand cinematic
     * replay ({@code /dungeontrain cinematic spawn}): a ground spot just off the side of the
     * track, <em>beside where the player currently is</em>, looking back at them. The search
     * is anchored on the player's current X (not the train's geometric centre, which on a long
     * moving train can be far away); Z/Y are deterministic from the track geometry (the train
     * runs along {@code trackCenterZ} at {@code trainY}), so no live-train lookup is needed.
     *
     * <p>Returns {@code null} — the caller's signal to fall back to the player's current view —
     * when the train dimension isn't loaded or the player isn't in it (the detached camera
     * renders in the player's own level, so a cross-dimension pose would be wrong).</p>
     */
    public static SpawnPlacement computeReplaySpawnPose(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return null;
        DungeonTrainWorldData data = DungeonTrainWorldData.get(server.overworld());
        ServerLevel trainLevel = server.getLevel(data.startingDimension().levelKey());
        if (trainLevel == null || player.level() != trainLevel) return null;

        // Anchor on the player's CURRENT X — the point on the track beside them. The
        // perpendicular search in computeGroundPoseAt then lands the camera just off the
        // side of the track near the player; allowWater since it's only a viewpoint.
        int trainY = data.getTrainY();
        TrackGeometry g = TrackGeometry.from(data.dims(), trainY);
        Vector3d focus = new Vector3d(player.getX(), trainY, g.trackCenterZ() + 0.5);
        return computeGroundPoseAt(trainLevel, data.dims(), trainY, focus, /*allowWater*/ true);
    }

    /**
     * Compute and cache the spawn placement that {@code TrainBootstrapEvents}
     * will pin the level's default spawn point to. The cached placement is
     * reused at the player's first {@code tryPlace} attempt so the resulting
     * teleport is a no-op for position.
     *
     * <p>The cache is also read by {@link PlayerFudgeSpawnMixin} to override
     * vanilla {@code adjustSpawnLocation} for first-time players. Respawn-time
     * placement computation must use {@link #computeBootstrapPlacement}
     * instead — it returns the same value without poisoning the cache.</p>
     */
    public static SpawnPlacement computeAndCacheBootstrapPlacement(
        ServerLevel trainLevel, CarriageDims dims, int trainY, int originX
    ) {
        SpawnPlacement placement = computeBootstrapPlacement(trainLevel, dims, trainY, originX);
        bootstrapPlacement = placement;
        LOGGER.info("[DungeonTrain] Bootstrap placement cached: pos=({}, {}, {}) yaw={} pitch={}",
            String.format("%.1f", placement.x()), placement.y(), String.format("%.1f", placement.z()),
            String.format("%.1f", placement.yaw()), String.format("%.1f", placement.pitch()));
        return placement;
    }

    /**
     * Walk down from the world ceiling through air/fluid/leaves/vines until
     * a solid block is hit. Returns the Y of that block (ground Y); caller
     * stands the player at {@code groundY + 1}. Returns
     * {@code WorldFloor.bedrockY(level) - 1} (sentinel: no ground found) if
     * every scanned block is passable. The scan stops at the world's bedrock
     * rather than the level's build floor, so it never descends into the
     * portal basement below it.
     */
    private static int findGroundY(ServerLevel level, int x, int z, boolean allowWater) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        // Stop at the world's floor, not the level's: below the bedrock is the portal system's
        // basement, and a twin structure's roof is not ground to stand a player on.
        int minY = WorldFloor.bedrockY(level);
        int startY = level.getMaxBuildHeight() - 1;
        for (int y = startY; y >= minY; y--) {
            pos.set(x, y, z);
            BlockState state = level.getBlockState(pos);
            // Camera-only allowWater: the water surface counts as ground so the
            // camera starts just above it rather than descending to the seabed.
            if (allowWater && !state.getFluidState().isEmpty()) {
                return y;
            }
            if (!isPassable(state)) {
                return y;
            }
        }
        return minY - 1;
    }

    /**
     * Mirrors {@code TrackGenerator.isPassable}: the player ground probe
     * treats air, fluids (water/lava), leaves, vines, the ice family,
     * and replaceable surface adornments (snow layers, tall grass, flowers,
     * etc.) as "keep descending" — any other block counts as ground.
     */
    private static boolean isPassable(BlockState state) {
        return state.isAir()
            || !state.getFluidState().isEmpty()
            || state.is(BlockTags.LEAVES)
            || state.is(Blocks.VINE)
            || state.is(BlockTags.ICE)
            || state.is(BlockTags.REPLACEABLE);
    }

    /**
     * Validates a candidate player position. Rejects positions in the void,
     * against the ceiling, with water/lava at body/head level (no submerged
     * spawns), with leaves at body/head level (the ground probe walks through
     * leaves to reach the trunk top, which can leave the player's body inside
     * the canopy), or with ice at body/head level (the ground probe also
     * descends through {@code BlockTags.ICE} so pillars and probes find the
     * true seabed under frozen oceans — without this guard, the analogue for
     * ice spikes lands the player at snow-Y but inside a tall ice column).
     */
    private static boolean isSafePlayerPos(ServerLevel level, int x, int y, int z, boolean allowWater) {
        if (y < WorldFloor.bedrockY(level) + VOID_CLEARANCE) return false;
        if (y > level.getMaxBuildHeight() - CEILING_CLEARANCE) return false;

        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        pos.set(x, y, z);
        BlockState body = level.getBlockState(pos);
        if (!allowWater && !body.getFluidState().isEmpty()) return false;
        if (body.is(BlockTags.LEAVES)) return false;
        if (body.is(BlockTags.ICE)) return false;
        pos.set(x, y + 1, z);
        BlockState head = level.getBlockState(pos);
        if (!allowWater && !head.getFluidState().isEmpty()) return false;
        if (head.is(BlockTags.LEAVES)) return false;
        if (head.is(BlockTags.ICE)) return false;
        return true;
    }

    /**
     * Returns {@code true} if a ray from {@code (fromX,Y,Z)} to {@code (toX,Y,Z)}
     * hits no solid block. Uses {@link ClipContext.Block#COLLIDER} so
     * full-cube terrain, leaves, and ice spikes block the ray; uses
     * {@link ClipContext.Fluid#NONE} so water/lava do NOT block (the player
     * can spawn near a coastal corridor and still see the train through
     * shallow water). The train itself lives in a Sable sub-level — its
     * blocks are NOT in this level, so this ray only intersects world terrain.
     *
     * <p>{@code level.clip} reads every block along the ray through the level, and on a
     * {@link ServerLevel} a read in an unloaded chunk is a synchronous chunk load. The ray is
     * refused up front unless every chunk under it is already loaded.</p>
     */
    private static boolean hasLineOfSight(
        ServerLevel level,
        double fromX, double fromY, double fromZ,
        double toX,   double toY,   double toZ
    ) {
        if (!rayChunksLoaded(level, fromX, fromZ, toX, toZ)) return false;
        Vec3 from = new Vec3(fromX, fromY, fromZ);
        Vec3 to   = new Vec3(toX,   toY,   toZ);
        HitResult hit = level.clip(new ClipContext(
            from, to,
            ClipContext.Block.COLLIDER,
            ClipContext.Fluid.NONE,
            (net.minecraft.world.entity.Entity) null
        ));
        return hit.getType() == HitResult.Type.MISS;
    }

    private record PlayerTarget(double px, int py, double pz) {}
}

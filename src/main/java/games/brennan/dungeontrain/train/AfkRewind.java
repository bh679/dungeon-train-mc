package games.brennan.dungeontrain.train;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.event.BoardingProgressEvents;
import games.brennan.dungeontrain.event.PlayerActivityTracker;
import games.brennan.dungeontrain.net.AfkRewindAckPacket;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.registry.ModMobEffects;
import games.brennan.dungeontrain.ship.CarriageDeck;
import games.brennan.dungeontrain.ship.sable.SableEntityCarry;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3dc;
import org.slf4j.Logger;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * An AFK pause rolls the train back to where the player stepped away.
 *
 * <p>In single player the pause menu stops the world, so a paused game is a stopped train. What is
 * left is the 2 to 5 minutes between the player going idle and {@code AfkAutoPause} opening the menu:
 * the train carried them that far with nobody at the keyboard. Just before the menu opens the client
 * asks for this ({@link games.brennan.dungeontrain.net.AfkRewindPacket}); the train is rolled back by
 * the ticks it <em>moved</em> in that time ({@link TrainMotionFreeze#rewind}), those blocks come off
 * the player's distance, and the client is told it may pause ({@link AfkRewindAckPacket}).</p>
 *
 * <p><b>Riders.</b> Sable carries whatever stands in a carriage through a one-frame pose jump (its
 * tracking sub-level re-derives the rider's position from the carriage's pose), and mobs spawned in
 * carriages live in plot space and move with it by construction. So nothing here moves entities; a
 * few ticks later, if the player is no longer on the train, they are put where the jump should have
 * left them, as a fallback.</p>
 *
 * <p><b>Only where it is safe.</b> An integrated server with one player that is not shared to LAN (a
 * pause there stops the world; a shared world never pauses, so a rolled-back train would only set off
 * again, and on a server one AFK player must never move a train others ride), a living ranked player
 * (not Free Play) standing on a train. Anything else is acked with no rewind, so the client pauses as
 * it always did. Shared worlds have their own rule: {@code event/MultiplayerAfk}.</p>
 *
 * <p><b>Measured on the server.</b> The window starts at the later of the player's last sign of
 * presence ({@link PlayerActivityTracker#lastPresenceTick}) and their last rewind, and is never longer
 * than the client's own idle time, so a delayed or forged request can only ask for less.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class AfkRewind {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Longest rewind (ticks): the 5-minute screen threshold plus a few seconds of slack. */
    static final long MAX_REWIND_TICKS = 20L * (300L + 10L);

    /**
     * Shorter idle than this (10 s) rolls nothing back: a window losing focus a second after the last
     * key press would otherwise jolt the train back a couple of blocks for nothing.
     */
    static final long MIN_REWIND_TICKS = 200L;

    /** How long the landing chunks are held loaded: long enough for the jump to land and settle. */
    private static final int LANDING_TICKET_TICKS = 100;

    /**
     * Holds the chunks the train lands in. Without it a rear carriage jumps into an unloaded chunk,
     * Sable parks it, and Sable and DT then both bring it back ("Plot already exists").
     */
    private static final TicketType<ChunkPos> LANDING_TICKET =
        TicketType.create("dungeontrain_afk_rewind_landing", Comparator.comparingLong(ChunkPos::toLong),
            LANDING_TICKET_TICKS);

    /** Ticks after the rewind before the ack, so Sable has carried the rider before the world stops. */
    static final int ACK_DELAY_TICKS = 3;

    /** Off the train and further than this from where the jump should have left them: put them there. */
    private static final double FALLBACK_DISTANCE = 4.0;

    /** Snapshot cadence, matching {@link PlayerActivityTracker}'s sampling. */
    private static final int SNAPSHOT_PERIOD_TICKS = 10;

    /** Where a player's idle window starts: the tick, and every train's frozen count at that tick. */
    private record WindowStart(long tick, Map<UUID, Long> frozenByTrain) {}

    /** A rewind waiting for Sable to carry the rider before the client is told to pause. */
    private record Pending(long requestTick, long ackAtTick, Vec3 expected, long blocks, double dx, double velX,
                           List<Rider> riders) {}

    /** A loose entity on the train (item, mob, pet) and where it stood when the rewind was asked for. */
    private record Rider(UUID id, Vec3 from) {}

    private static final Map<UUID, WindowStart> WINDOW_START = new HashMap<>();
    private static final Map<UUID, Long> LAST_REWIND_TICK = new HashMap<>();
    private static final Map<UUID, Pending> PENDING = new HashMap<>();

    private AfkRewind() {}

    // ------------------------------------------------------------ pure rules

    /**
     * Ticks of travel to roll back. The window runs from {@code windowStart} to {@code now}, no longer
     * than {@code clientIdleTicks}; ticks the train stood frozen in it are left out (it did not move);
     * the answer is clamped to {@code [0, MAX_REWIND_TICKS]}.
     */
    static long rewindTicks(long now, long windowStart, long clientIdleTicks, long frozenInWindow) {
        if (windowStart < 0L || now <= windowStart) return 0L;
        long idle = Math.min(now - windowStart, Math.max(0L, clientIdleTicks));
        long moving = idle - Math.max(0L, frozenInWindow);
        if (moving < MIN_REWIND_TICKS) return 0L;
        return Math.min(MAX_REWIND_TICKS, moving);
    }

    /** May this player be rewound at all? See the class note. */
    static boolean eligible(boolean dedicated, boolean published, int playersOnline, boolean alive,
                            boolean spectator, boolean freePlay) {
        return !dedicated && !published && playersOnline == 1 && alive && !spectator && !freePlay;
    }

    // --------------------------------------------------------------- request

    /** The client is about to auto-pause after {@code clientIdleMs} of no input. Server thread. */
    public static void request(ServerPlayer player, long clientIdleMs) {
        MinecraftServer server = player.getServer();
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        UUID uuid = player.getUUID();
        if (server == null || PENDING.containsKey(uuid)) return;
        boolean ok = eligible(server.isDedicatedServer(), server.isPublished(), server.getPlayerCount(), player.isAlive(),
            player.isSpectator(), player.hasEffect(ModMobEffects.FREE_PLAY));
        Map.Entry<UUID, List<Trains.Carriage>> train = ok ? trainUnder(level, player) : null;
        if (train == null) {
            DungeonTrainNet.sendTo(player, new AfkRewindAckPacket(false));
            return;
        }
        UUID trainId = train.getKey();
        long start = windowStart(uuid);
        WindowStart snap = WINDOW_START.get(uuid);
        long frozenAtStart = snap != null && snap.tick() == start
            ? snap.frozenByTrain().getOrDefault(trainId, TrainMotionFreeze.frozenTicks(trainId))
            : TrainMotionFreeze.frozenTicks(trainId);
        long ticks = rewindTicks(now, start, clientIdleMs / 50L,
            TrainMotionFreeze.frozenTicks(trainId) - frozenAtStart);
        Vector3dc velocity = train.getValue().get(0).provider().getTargetVelocity();
        double dx = -TrainTransformProvider.travelDistance(velocity.x(), ticks);
        if (ticks <= 0L || Math.abs(dx) < 1.0) {
            DungeonTrainNet.sendTo(player, new AfkRewindAckPacket(false));
            return;
        }
        apply(player, trainId, train.getValue(), ticks, dx, now);
    }

    private static void apply(ServerPlayer player, UUID trainId, List<Trains.Carriage> carriages,
                              long ticks, double dx, long now) {
        UUID uuid = player.getUUID();
        ServerLevel level = player.serverLevel();
        loadLanding(level, carriages, dx);
        List<Rider> riders = looseRiders(level, carriages, player);
        TrainMotionFreeze.rewind(trainId, ticks);
        // Now, not at the ack: one left where it stood is in front of the train once it has jumped, and
        // the train clears what is in front of it (TrainTickEvents#killEntitiesAhead) — pets included.
        int moved = moveRiders(level, riders, dx);
        if (moved > 0) LOGGER.info("[DungeonTrain] AFK rewind: moved {} loose item(s)/mob(s) back with the train", moved);
        TrainCarriageAppender.shiftLineFixForRewind(trainId, dx);
        long blocks = Math.round(Math.abs(dx));
        player.getData(ModDataAttachments.PLAYER_RUN_STATE.get()).subtractDistance(Math.abs(dx));
        player.getData(ModDataAttachments.AFK_LIFE_STATS.get()).addRewind(blocks);
        BoardingProgressEvents.forgetDistanceBaseline(uuid);
        LAST_REWIND_TICK.put(uuid, now);
        WINDOW_START.put(uuid, new WindowStart(now, frozenSnapshot()));
        PENDING.put(uuid, new Pending(now, now + ACK_DELAY_TICKS, player.position().add(dx, 0.0, 0.0), blocks, dx,
            velocityX(carriages), riders));
        LOGGER.info("[DungeonTrain] AFK rewind: {} {} ticks, {} blocks (train {})",
            player.getGameProfile().getName(), ticks, blocks, trainId);
    }

    // ------------------------------------------------------------------ tick

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        long tick = server.overworld().getGameTime();
        if (tick % SNAPSHOT_PERIOD_TICKS == 0L) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) snapshotIfNewInput(player);
        }
        if (PENDING.isEmpty()) return;
        PENDING.entrySet().removeIf(e -> {
            ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
            if (player == null) return true;
            if (player.serverLevel().getGameTime() < e.getValue().ackAtTick()) return false;
            finish(player, e.getValue());
            return true;
        });
    }

    /** Sable has had its ticks: check the player came along, tell them, let the client pause. */
    private static void finish(ServerPlayer player, Pending pending) {
        // Put the player exactly where the jump should have left them, carried on by the ticks since.
        // Sable's carry through a one-tick jump is not to be trusted with them: its inherited velocity
        // can read the jump as speed and fling them hundreds of blocks (seen in testing). Shed it here
        // for the server; the client sheds its own copy on the ack, which is the one that moves them.
        long since = player.serverLevel().getGameTime() - pending.requestTick();
        Vec3 to = pending.expected().add(TrainTransformProvider.travelDistance(pending.velX(), since), 0.0, 0.0);
        double off = player.position().distanceTo(to);
        SableEntityCarry.shed(player);
        player.connection.teleport(to.x, to.y, to.z, player.getYRot(), player.getXRot());
        BoardingProgressEvents.forgetDistanceBaseline(player.getUUID());
        if (off > FALLBACK_DISTANCE) {
            LOGGER.warn("[DungeonTrain] AFK rewind: {} was {} blocks from their spot, put back",
                player.getGameProfile().getName(), String.format("%.1f", off));
        }
        int fixed = settleRiders(player.serverLevel(), pending);
        if (fixed > 0) LOGGER.info("[DungeonTrain] AFK rewind: put {} rider(s) back after the jump", fixed);
        player.sendSystemMessage(Component.translatable("chat.dungeontrain.afk_rewind"));
        DungeonTrainNet.sendTo(player, new AfkRewindAckPacket(true));
    }

    // --------------------------------------------------------------- helpers

    /**
     * Load, now and for {@link #LANDING_TICKET_TICKS}, every chunk the train will stand in once moved
     * {@code dx} along X. Synchronous: these are chunks the train passed minutes ago, so they are
     * generated and come off disk. Once the ticket lapses they unload like any the train leaves behind.
     */
    private static void loadLanding(ServerLevel level, List<Trains.Carriage> carriages, double dx) {
        double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        for (Trains.Carriage c : carriages) {
            var bb = c.ship().worldAABB();
            minX = Math.min(minX, bb.minX()); maxX = Math.max(maxX, bb.maxX());
            minZ = Math.min(minZ, bb.minZ()); maxZ = Math.max(maxZ, bb.maxZ());
        }
        if (!Double.isFinite(minX) || !Double.isFinite(minZ)) return;
        int loaded = 0;
        long startNs = System.nanoTime();
        for (int cx = (int) Math.floor((minX + dx) / 16.0); cx <= (int) Math.floor((maxX + dx) / 16.0); cx++) {
            for (int cz = (int) Math.floor(minZ / 16.0); cz <= (int) Math.floor(maxZ / 16.0); cz++) {
                ChunkPos pos = new ChunkPos(cx, cz);
                level.getChunkSource().addRegionTicket(LANDING_TICKET, pos, 1, pos);
                if (level.getChunkSource().getChunkNow(cx, cz) == null) {
                    level.getChunk(cx, cz);
                    loaded++;
                }
            }
        }
        if (loaded > 0) {
            LOGGER.info("[DungeonTrain] AFK rewind: loaded {} landing chunk(s) first in {} ms", loaded,
                (System.nanoTime() - startNs) / 1_000_000L);
        }
    }

    /**
     * Items, mobs and pets standing in the train. Sable carries the player through the jump but not
     * these, so {@link #moveRiders} puts them back where they stood relative to it.
     */
    private static List<Rider> looseRiders(ServerLevel level, List<Trains.Carriage> carriages, ServerPlayer player) {
        List<Rider> out = new java.util.ArrayList<>();
        for (Trains.Carriage c : carriages) {
            var bb = c.ship().worldAABB();
            AABB box = new AABB(bb.minX() - 1.0, bb.minY(), bb.minZ() - 1.0, bb.maxX() + 1.0, bb.maxY() + 1.0, bb.maxZ() + 1.0);
            for (Entity e : level.getEntities((Entity) null, box, e -> !(e instanceof Player) && !e.isPassenger())) {
                if (CarriageDeck.isOnTrainFootprint(carriages, e)) out.add(new Rider(e.getUUID(), e.position()));
            }
        }
        return List.copyOf(out);
    }

    /**
     * Move each rider back with the train, to where it stood shifted by {@code dx}. Same tick as the
     * rewind, before the carriages have moved: it waits a tick in the air where its carriage arrives.
     */
    private static int moveRiders(ServerLevel level, List<Rider> riders, double dx) {
        int moved = 0;
        for (Rider r : riders) {
            Entity e = level.getEntity(r.id());
            if (e == null || !e.isAlive()) continue;
            place(e, r.from().add(dx, 0.0, 0.0));
            moved++;
        }
        return moved;
    }

    /**
     * A few ticks on: any rider not where the train left it (Sable carried it through the jump as well,
     * or it slid) goes back to its spot. Returns how many had to be put back.
     */
    private static int settleRiders(ServerLevel level, Pending pending) {
        int fixed = 0;
        for (Rider r : pending.riders()) {
            Entity e = level.getEntity(r.id());
            if (e == null || !e.isAlive()) {
                LOGGER.debug("[DungeonTrain] AFK rewind rider {}: gone after the move", r.id());
                continue;
            }
            Vec3 expected = r.from().add(pending.dx(), 0.0, 0.0);
            double off = Math.abs(e.getX() - expected.x);
            LOGGER.debug("[DungeonTrain] AFK rewind rider {} ({}): {} blocks from its spot", r.id(),
                e.getType().getDescriptionId(), String.format("%.1f", off));
            if (off > FALLBACK_DISTANCE) {
                place(e, expected);
                fixed++;
            }
        }
        return fixed;
    }

    private static void place(Entity e, Vec3 to) {
        e.teleportTo(to.x, to.y, to.z);
        e.setDeltaMovement(Vec3.ZERO);
        e.resetFallDistance();
    }

    private static double velocityX(List<Trains.Carriage> carriages) {
        return carriages.isEmpty() ? 0.0 : carriages.get(0).provider().getTargetVelocity().x();
    }

    /** The later of the player's last sign of presence and their last rewind; -1 if unknown. */
    private static long windowStart(UUID uuid) {
        long presence = PlayerActivityTracker.lastPresenceTick(uuid);
        long rewound = LAST_REWIND_TICK.getOrDefault(uuid, -1L);
        return Math.max(presence, rewound);
    }

    /** Take a frozen-count snapshot when the player's window has moved on, so frozen time inside it is known. */
    private static void snapshotIfNewInput(ServerPlayer player) {
        UUID uuid = player.getUUID();
        long start = windowStart(uuid);
        if (start < 0L) return;
        WindowStart prev = WINDOW_START.get(uuid);
        if (prev != null && prev.tick() == start) return;
        WINDOW_START.put(uuid, new WindowStart(start, frozenSnapshot()));
    }

    private static Map<UUID, Long> frozenSnapshot() {
        Map<UUID, Long> out = new HashMap<>();
        for (UUID id : Trains.registeredTrainIds()) out.put(id, TrainMotionFreeze.frozenTicks(id));
        return Map.copyOf(out);
    }

    /** The train whose footprint holds the player, or null. */
    private static Map.Entry<UUID, List<Trains.Carriage>> trainUnder(ServerLevel level, ServerPlayer player) {
        for (Map.Entry<UUID, List<Trains.Carriage>> e : Trains.byTrainId(level).entrySet()) {
            if (!e.getValue().isEmpty() && CarriageDeck.isOnTrainFootprint(e.getValue(), player)) return e;
        }
        return null;
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID uuid = event.getEntity().getUUID();
        WINDOW_START.remove(uuid);
        LAST_REWIND_TICK.remove(uuid);
        PENDING.remove(uuid);
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        WINDOW_START.clear();
        LAST_REWIND_TICK.clear();
        PENDING.clear();
    }
}

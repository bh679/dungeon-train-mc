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
import net.minecraft.network.chat.Component;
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
 * <p><b>Only where it is safe.</b> An integrated server with one player (a pause there stops the
 * world; on a server one AFK player must never move a train others ride), a living ranked player
 * (not Free Play) standing on a train. Anything else is acked with no rewind, so the client pauses as
 * it always did.</p>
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

    /** Ticks after the rewind before the ack, so Sable has carried the rider before the world stops. */
    static final int ACK_DELAY_TICKS = 3;

    /** Off the train and further than this from where the jump should have left them: put them there. */
    private static final double FALLBACK_DISTANCE = 4.0;

    /** Snapshot cadence, matching {@link PlayerActivityTracker}'s sampling. */
    private static final int SNAPSHOT_PERIOD_TICKS = 10;

    /** Where a player's idle window starts: the tick, and every train's frozen count at that tick. */
    private record WindowStart(long tick, Map<UUID, Long> frozenByTrain) {}

    /** A rewind waiting for Sable to carry the rider before the client is told to pause. */
    private record Pending(long ackAtTick, Vec3 expected, long blocks) {}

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
        return Math.max(0L, Math.min(MAX_REWIND_TICKS, moving));
    }

    /** May this player be rewound at all? See the class note. */
    static boolean eligible(boolean dedicated, int playersOnline, boolean alive, boolean spectator,
                            boolean freePlay) {
        return !dedicated && playersOnline == 1 && alive && !spectator && !freePlay;
    }

    // --------------------------------------------------------------- request

    /** The client is about to auto-pause after {@code clientIdleMs} of no input. Server thread. */
    public static void request(ServerPlayer player, long clientIdleMs) {
        MinecraftServer server = player.getServer();
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        UUID uuid = player.getUUID();
        if (server == null || PENDING.containsKey(uuid)) return;
        boolean ok = eligible(server.isDedicatedServer(), server.getPlayerCount(), player.isAlive(),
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
        apply(player, trainId, ticks, dx, now);
    }

    private static void apply(ServerPlayer player, UUID trainId, long ticks, double dx, long now) {
        UUID uuid = player.getUUID();
        TrainMotionFreeze.rewind(trainId, ticks);
        TrainCarriageAppender.shiftLineFixForRewind(trainId, dx);
        long blocks = Math.round(Math.abs(dx));
        player.getData(ModDataAttachments.PLAYER_RUN_STATE.get()).subtractDistance(Math.abs(dx));
        player.getData(ModDataAttachments.AFK_LIFE_STATS.get()).addRewind(blocks);
        BoardingProgressEvents.forgetDistanceBaseline(uuid);
        LAST_REWIND_TICK.put(uuid, now);
        WINDOW_START.put(uuid, new WindowStart(now, frozenSnapshot()));
        PENDING.put(uuid, new Pending(now + ACK_DELAY_TICKS, player.position().add(dx, 0.0, 0.0), blocks));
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
        Map.Entry<UUID, List<Trains.Carriage>> train = trainUnder(player.serverLevel(), player);
        if (train == null && player.position().distanceTo(pending.expected()) > FALLBACK_DISTANCE) {
            LOGGER.warn("[DungeonTrain] AFK rewind: {} was not carried ({} from expected), moving them",
                player.getGameProfile().getName(),
                String.format("%.1f", player.position().distanceTo(pending.expected())));
            Vec3 to = pending.expected();
            player.teleportTo(player.serverLevel(), to.x, to.y, to.z, player.getYRot(), player.getXRot());
            BoardingProgressEvents.forgetDistanceBaseline(player.getUUID());
        }
        player.sendSystemMessage(Component.translatable("chat.dungeontrain.afk_rewind"));
        DungeonTrainNet.sendTo(player, new AfkRewindAckPacket(true));
    }

    // --------------------------------------------------------------- helpers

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

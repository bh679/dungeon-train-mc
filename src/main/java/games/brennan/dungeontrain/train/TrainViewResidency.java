package games.brennan.dungeontrain.train;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.ship.ManagedShip;
import games.brennan.dungeontrain.ship.Shipyard;
import games.brennan.dungeontrain.ship.Shipyards;
import games.brennan.dungeontrain.ship.sable.DeadRiderAnchors;
import games.brennan.dungeontrain.util.ThrottledLog;
import dev.ryanhcode.sable.SableConfig;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.joml.primitives.AABBdc;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;

/**
 * Keeps every carriage group a player can still see loaded, so the train does not vanish in front of
 * somebody who has left it.
 *
 * <h2>What goes wrong without it</h2>
 * <p>The appender holds the train only while somebody is within {@code NEAR_RADIUS} (128 blocks) of a
 * carriage. Past that it releases its tickets and Sable culls every group outside the player's
 * <em>simulation</em> distance (about 10 chunks), while their <em>render</em> distance is usually far
 * more. A player who glides off the back of the train watched it disappear while it was still on
 * screen (OscarCarogna, report 9Q1CFPZ7, flying over the Stacks).</p>
 *
 * <h2>What it does, and does not, do</h2>
 * <p>Every {@link #PERIOD_TICKS} it holds each live group within a player's view distance
 * (horizontal, {@link #viewChunks}, capped at Sable's tracking range by {@link #reachBlocks}) with its own {@link Shipyard.Hold#IN_VIEW} ticket, and releases
 * the rest. It never spawns or extends anything: the train drives on and leaves view by itself, at
 * which point it is released and culled as before. A hold only keeps a live sub-level live, so a
 * group already culled stays culled.</p>
 *
 * <p>Tickets Sable persists at save are swept by {@link Shipyard#releaseAllForceLoads()} on the next
 * load, like the portal rooms' (see {@code PortalPairResidency}).</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class TrainViewResidency {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Ticks between passes. Half a second: a group can't leave Sable's bubble faster than that. */
    static final int PERIOD_TICKS = 10;

    /** View distance used when neither the player nor the server reports one. */
    static final int FALLBACK_VIEW_CHUNKS = 10;

    /** The appender's "near the train" radius: holds that start beyond it are the case this exists for. */
    private static final double NEAR_RADIUS = 128.0;

    /** Per level: sub-level id → the handle we hold it through. Server thread only. */
    private static final Map<ResourceKey<Level>, Map<UUID, ManagedShip>> TICKETED = new HashMap<>();

    /** Throttle for the INFO line, which reaches player logs. */
    private static final ThrottledLog OFF_TRAIN_LOG = new ThrottledLog(60_000L);

    private TrainViewResidency() {}

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (level.getGameTime() % PERIOD_TICKS != 0) return;
        List<ServerPlayer> players = DeadRiderAnchors.withDead(level);
        Map<UUID, ManagedShip> held = TICKETED.get(level.dimension());
        if (players.isEmpty() && (held == null || held.isEmpty())) return;
        try {
            sync(level, players, TICKETED.computeIfAbsent(level.dimension(), k -> new HashMap<>()));
        } catch (RuntimeException e) {
            LOGGER.error("[DungeonTrain] In-view train hold failed in {}", level.dimension().location(), e);
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        TICKETED.clear(); // tickets themselves are swept by releaseAllForceLoads on the next load
    }

    /** Hold exactly the in-view groups of {@code level} and release every other ticket held there. */
    private static void sync(ServerLevel level, List<ServerPlayer> players, Map<UUID, ManagedShip> held) {
        Shipyard shipyard = Shipyards.of(level);
        Map<UUID, ManagedShip> inView = new HashMap<>();
        boolean anyNearTrain = false;
        double trackingRange = SableConfig.SUB_LEVEL_TRACKING_RANGE.getAsDouble();
        for (Trains.Carriage c : Trains.allCarriages(level)) {
            ManagedShip ship = c.ship();
            if (!ship.isResident()) continue;
            AABBdc aabb = ship.worldAABB();
            for (ServerPlayer p : players) {
                if (inView(aabb, p.getX(), p.getZ(), reachBlocks(viewChunks(level, p), trackingRange))) {
                    inView.put(ship.subLevelId(), ship);
                    if (horizontalDistSq(aabb, p.getX(), p.getZ()) <= NEAR_RADIUS * NEAR_RADIUS) anyNearTrain = true;
                    break;
                }
            }
        }

        int added = 0;
        for (Map.Entry<UUID, ManagedShip> e : inView.entrySet()) {
            if (held.containsKey(e.getKey())) continue;
            shipyard.forceLoad(e.getValue(), Shipyard.Hold.IN_VIEW);
            held.put(e.getKey(), e.getValue());
            added++;
        }

        int released = 0;
        for (Iterator<Map.Entry<UUID, ManagedShip>> it = held.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, ManagedShip> e = it.next();
            if (inView.containsKey(e.getKey())) continue;
            shipyard.releaseForceLoad(e.getValue(), Shipyard.Hold.IN_VIEW);
            it.remove();
            released++;
        }

        if (added > 0 || released > 0) {
            LOGGER.debug("[DungeonTrain] In-view hold in {}: +{} -{} group(s), {} held",
                level.dimension().location(), added, released, held.size());
        }
        if (added > 0 && !anyNearTrain) {
            OptionalLong repeats = OFF_TRAIN_LOG.record();
            if (repeats.isPresent()) {
                LOGGER.info("[DungeonTrain] Holding {} train group(s) in view of a player off the train ({} such pass(es) in the last {}s)",
                    inView.size(), repeats.getAsLong(), OFF_TRAIN_LOG.intervalSeconds());
            }
        }
    }

    /**
     * The chunks {@code player} can see: the smaller of what their client asks for and what the
     * server sends, since a chunk the server never sends is never drawn.
     */
    static int viewChunks(ServerLevel level, ServerPlayer player) {
        return effectiveViewChunks(player.requestedViewDistance(),
            level.getServer().getPlayerList().getViewDistance());
    }

    /** Pure core of {@link #viewChunks}: a non-positive value means "not reported". */
    static int effectiveViewChunks(int requested, int server) {
        if (requested > 0 && server > 0) return Math.min(requested, server);
        if (requested > 0) return requested;
        if (server > 0) return server;
        return FALLBACK_VIEW_CHUNKS;
    }

    /**
     * How far a player can see a carriage: their view distance, but never past Sable's
     * {@code sub_level_tracking_range} (320 by default), beyond which Sable stops sending sub-levels to
     * that client at all, so holding one further out would cost physics and show nothing.
     */
    static double reachBlocks(int viewChunks, double trackingRange) {
        double view = viewChunks * 16.0;
        return trackingRange > 0 ? Math.min(view, trackingRange) : view;
    }

    /** Is {@code aabb} within {@code reach} blocks of the point, horizontally? Height is ignored. */
    static boolean inView(AABBdc aabb, double px, double pz, double reach) {
        return horizontalDistSq(aabb, px, pz) <= reach * reach;
    }

    /** Squared horizontal distance from a point to an AABB ({@code 0} = above or inside it). */
    static double horizontalDistSq(AABBdc aabb, double px, double pz) {
        double dx = Math.max(0, Math.max(aabb.minX() - px, px - aabb.maxX()));
        double dz = Math.max(0, Math.max(aabb.minZ() - pz, pz - aabb.maxZ()));
        return dx * dx + dz * dz;
    }

    /** How many groups are held right now — for diagnostics and tests. */
    public static int held() {
        int n = 0;
        for (Map<UUID, ManagedShip> m : TICKETED.values()) n += m.size();
        return n;
    }
}

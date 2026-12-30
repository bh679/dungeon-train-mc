package games.brennan.dungeontrain.liveroom;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.cheat.OffRecordWorld;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.event.ContentModeMirror;
import games.brennan.dungeontrain.event.NetworkConsentMirror;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Optional;

/**
 * The way in to live rooms: a dimensional carriage room shared with a real player in another world.
 * Nobody changes world. Each world keeps one link to a small relay, and the other world's players
 * are drawn here as stand-ins.
 *
 * <p>Call {@link #lookup} on the server thread, about 96 blocks before the room. It returns at once.
 * The {@link LiveRoomListener} hears the answer later, always on the server thread: nobody yet,
 * matched as host, or matched as joiner. Call {@link LiveRoomLookup#inside} when a rider steps into
 * the room and {@link LiveRoomLookup#cancel} when the riders have left. Any failure is logged and leaves the room a normal one.</p>
 *
 * <p>The link opens on the first lookup that passes the gates ({@link LiveRoomGates}) and closes when
 * the server stops. A world that fails a gate never opens it.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class LiveRooms {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Server thread only. */
    private static LiveRoomConnection connection;
    /** Answers that need no relay (a gate said no), held for the next tick so no listener runs inside {@link #lookup}. */
    private static final ArrayDeque<Runnable> GATED = new ArrayDeque<>();

    private LiveRooms() {}

    /**
     * Look for another world stamping the same room.
     *
     * @param room     the room's name
     * @param riders   everyone with the train; their order is their pose slot, 0 first
     * @param carriage how deep the train is at the room's door
     */
    public static LiveRoomLookup lookup(String room, List<ServerPlayer> riders, int carriage, LiveRoomListener listener) {
        Optional<LiveRoomRelayAddress> relay = relay();
        LiveRoomGates.Verdict verdict = gate(riders, relay.isPresent());
        if (!verdict.allowed()) {
            LOGGER.info("[DungeonTrain] Live room: not looking for room '{}', {}", room, verdict.why());
            Solo solo = new Solo(verdict.why());
            GATED.add(() -> listener.onLookup(solo));
            return solo;
        }
        // Fetching a ticket for the lead rider is not built yet: a dev run is handed one (LiveRoomTicket).
        Optional<String> ticket = LiveRoomTicket.fromEnvironment();
        if (ticket.isEmpty()) {
            LOGGER.info("[DungeonTrain] Live room: not looking for room '{}', there is no room ticket", room);
            Solo solo = new Solo("there is no room ticket");
            GATED.add(() -> listener.onLookup(solo));
            return solo;
        }
        if (connection == null) {
            connection = new LiveRoomConnection(relay.get());
            LOGGER.info("[DungeonTrain] Live room: link to the relay started");
        }
        boolean freePlay = riders.stream().anyMatch(RunIntegrity::isCheated);
        return connection.lookup(new LiveRoomRequest(room, DungeonTrainNet.PROTOCOL_VERSION, freePlay, carriage,
            riders.stream().map(ServerPlayer::getUUID).toList(), ticket.get()), listener);
    }

    /** May these riders' world look at all? Which gate says no, if one does. */
    public static LiveRoomGates.Verdict gate(List<ServerPlayer> riders) {
        return gate(riders, relay().isPresent());
    }

    private static LiveRoomGates.Verdict gate(List<ServerPlayer> riders, boolean relaySet) {
        return LiveRoomGates.check(OffRecordWorld.isApart(), relaySet, riders.stream()
            .map(rider -> new LiveRoomGates.Rider(ContentModeMirror.isKid(rider), NetworkConsentMirror.isGranted(rider)))
            .toList());
    }

    /** No relay exists in production yet, so only a dev build can be pointed at one. */
    private static Optional<LiveRoomRelayAddress> relay() {
        return DungeonTrain.isDevBuild() ? LiveRoomRelayAddress.fromEnvironment() : Optional.empty();
    }

    /** One line on the link, for the debug command. */
    public static String status() {
        return connection == null ? "no link open" : connection.status();
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        Runnable gated;
        while ((gated = GATED.poll()) != null) {
            try {
                gated.run();
            } catch (RuntimeException e) {
                LOGGER.error("[DungeonTrain] Live room: a listener failed; the room carries on", e);
            }
        }
        if (connection != null) connection.drain();
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        GATED.clear();
        if (connection == null) return;
        connection.close();
        connection = null;
        LOGGER.info("[DungeonTrain] Live room: link to the relay closed");
    }

    /** A lookup that never went out. */
    private record Solo(String reason) implements LiveRoomLookup {
        @Override public State state() { return State.SOLO; }

        @Override public LiveRoomSession session() { return null; }

        @Override public void inside(boolean inside) {}

        @Override public void cancel() {}
    }
}

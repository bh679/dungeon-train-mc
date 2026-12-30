package games.brennan.dungeontrain.liveroom;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.builder.relay.RelayOwnerProof;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;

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
 * <p>The relay asks for a room ticket. The world fetches one for its host from the website relay
 * ({@link LiveRoomTicketFetcher}), off the server thread, when a lookup starts, and keeps it fresh while
 * the lookup is open ({@link LiveRoomTicketedLookup}). No ticket, for any reason, means a normal room.</p>
 *
 * <p>The link opens on the first lookup that passes the gates ({@link LiveRoomGates}) and closes when
 * the server stops. A world that fails a gate never opens it.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class LiveRooms {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Server thread only. */
    private static LiveRoomConnection connection;
    /**
     * Work for the next server tick: answers that need no relay (a gate said no), held so no listener
     * runs inside {@link #lookup}, and ticket fetches coming back from other threads.
     */
    private static final Queue<Runnable> GATED = new ConcurrentLinkedQueue<>();
    /** Lookups that fetch their own ticket and are not over yet. Server thread only. */
    private static final List<LiveRoomTicketedLookup> TICKETED = new ArrayList<>();
    /** Made on the first fetch: a world that never looks never opens an HTTP client. Server thread only. */
    private static LiveRoomTicketFetcher tickets;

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
        if (!verdict.allowed()) return solo(room, verdict.why(), listener);
        // A dev run may be handed a ticket (LiveRoomTicket); otherwise the world fetches its own.
        Optional<String> handed = LiveRoomTicket.fromEnvironment();
        if (handed.isPresent()) return open(relay.get(), room, riders, carriage, handed.get(), listener);
        TICKETED.removeIf(LiveRoomTicketedLookup::over);
        if (!TICKETED.isEmpty()) return solo(room, "another lookup is already open", listener);
        // Only a player's own game can prove who they are, so the ticket is the host's.
        Optional<ServerPlayer> host = riders.stream()
            .filter(rider -> rider.getServer() != null && rider.getServer().isSingleplayerOwner(rider.getGameProfile()))
            .findFirst();
        if (host.isEmpty()) return solo(room, "the world's host is not with the train", listener);
        LiveRoomTicketedLookup ticketed = ticketed(relay.get(), room, riders, carriage, host.get(), listener);
        TICKETED.add(ticketed);
        return ticketed.start();
    }

    private static LiveRoomLookup solo(String room, String why, LiveRoomListener listener) {
        LOGGER.info("[DungeonTrain] Live room: not looking for room '{}', {}", room, why);
        Solo solo = new Solo(why);
        GATED.add(() -> listener.onLookup(solo));
        return solo;
    }

    /** Start the real lookup. Server thread. */
    private static LiveRoomLookup open(LiveRoomRelayAddress relay, String room, List<ServerPlayer> riders, int carriage,
                                       String ticket, LiveRoomListener listener) {
        if (connection == null) {
            connection = new LiveRoomConnection(relay);
            LOGGER.info("[DungeonTrain] Live room: link to the relay started");
        }
        boolean freePlay = riders.stream().anyMatch(RunIntegrity::isCheated);
        return connection.lookup(new LiveRoomRequest(room, DungeonTrainNet.PROTOCOL_VERSION, freePlay, carriage,
            riders.stream().map(ServerPlayer::getUUID).toList(), ticket), listener);
    }

    /** A lookup that fetches the host's ticket from the website relay, then looks, and keeps the ticket fresh. */
    private static LiveRoomTicketedLookup ticketed(LiveRoomRelayAddress relay, String room, List<ServerPlayer> riders,
                                                   int carriage, ServerPlayer host, LiveRoomListener listener) {
        String baseUrl = DungeonTrain.relayBaseUrl();
        UUID uuid = host.getUUID();
        String name = host.getGameProfile().getName();
        LiveRoomTicketFetcher.Proof proof = refused -> {
            if (refused != null) RelayOwnerProof.forgetRefused(baseUrl, uuid, refused);
            return RelayOwnerProof.obtain(host, baseUrl).thenApply(held -> held == null ? "" : held.serverId());
        };
        LiveRoomTicketedLookup.Link link = new LiveRoomTicketedLookup.Link() {
            @Override public LiveRoomLookup open(String ticket, LiveRoomListener to) {
                return LiveRooms.open(relay, room, riders, carriage, ticket, to);
            }

            @Override public void renew(LiveRoomLookup open, String ticket) {
                if (connection != null) connection.renew(open, ticket);
            }

            @Override public boolean ticketRanOut(LiveRoomLookup ended) {
                return connection != null && connection.ticketRanOut(ended);
            }
        };
        if (tickets == null) tickets = LiveRoomTicketFetcher.overHttp();
        LiveRoomTicketFetcher fetcher = tickets;
        return new LiveRoomTicketedLookup(room, wanted -> fetcher.fetch(baseUrl, uuid, name, proof, wanted),
            // The riders may have changed their minds, or the world its kind, while the ticket was on its way.
            () -> {
                LiveRoomGates.Verdict now = gate(riders, true);
                return now.allowed() ? null : now.why();
            },
            link, GATED::add, System::currentTimeMillis, listener);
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
        if (!TICKETED.isEmpty()) {
            TICKETED.removeIf(LiveRoomTicketedLookup::over);
            TICKETED.forEach(LiveRoomTicketedLookup::tick);
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        GATED.clear();
        TICKETED.forEach(LiveRoomTicketedLookup::cancel);
        TICKETED.clear();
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

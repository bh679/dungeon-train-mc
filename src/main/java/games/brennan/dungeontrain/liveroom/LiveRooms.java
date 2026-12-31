package games.brennan.dungeontrain.liveroom;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.builder.relay.RelayOwnerProof;
import games.brennan.dungeontrain.cheat.OffRecordWorld;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.event.ContentModeMirror;
import games.brennan.dungeontrain.event.NetworkConsentMirror;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.properties.Property;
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
 * <p>Shared rooms are for Ranked worlds only. {@link #gate} is the one question "may this world look
 * right now": no rider in Free Play, none in Kid mode, every rider has allowed internet access, and the
 * world is not off-record. It is asked when a lookup opens, on every server tick while a lookup or a
 * match is open, and whenever a room ticket is fetched, renewed or used ({@link LiveRoomGatedLookup}).
 * When it turns false a look is dropped and a match is ended at once
 * ({@link LiveRoomListener#onGateClosed}, then {@link LiveRoomLookup.State#GATE_CLOSED}).</p>
 *
 * <p>The link opens on the first lookup that passes the gate and closes when the server stops. A world
 * that fails it never opens the link and makes no relay call.</p>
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
    /** Lookups that are not over yet: each asks the gate again every tick. Server thread only. */
    private static final List<LiveRoomGatedLookup> OPEN = new ArrayList<>();
    /** Those of them that fetch their own ticket. Server thread only. */
    private static final List<LiveRoomTicketedLookup> TICKETED = new ArrayList<>();
    /** Made on the first fetch: a world that never looks never opens an HTTP client. Server thread only. */
    private static LiveRoomTicketFetcher tickets;
    /** {@link #blockList()}, once worked out. */
    private static volatile Integer blockList;

    private LiveRooms() {}

    /**
     * Look for another world to share a room with. Any room can be joined: two worlds are paired when
     * a room copy from one fits the other (same carriage size, same block list), whatever their rooms.
     * After a match ends with a player still inside, {@link LiveRoomLookup#again} makes the room
     * joinable once more.
     *
     * @param room     the room's name, for logs
     * @param riders   everyone with the train right now; their order is their pose slot, 0 first. Asked
     *                 again every server tick while the lookup or its match is open, so a rider who joins
     *                 or leaves the train is seen by the gate
     * @param strength the number this world is paired on, read once when the look goes out
     */
    public static LiveRoomLookup lookup(String room, Supplier<List<ServerPlayer>> riders, LiveRoomStrength strength,
                                        LiveRoomListener listener) {
        return begin(room, riders, strength, listener, false);
    }

    /** @param inside a player is already in the room: true only for {@link LiveRoomLookup#again} */
    private static LiveRoomLookup begin(String room, Supplier<List<ServerPlayer>> riders, LiveRoomStrength strength,
                                        LiveRoomListener listener, boolean inside) {
        Optional<LiveRoomRelayAddress> relay = relay();
        List<ServerPlayer> aboard = now(riders);
        LiveRoomGates.Verdict verdict = gate(aboard, relay.isPresent());
        if (!verdict.allowed()) return solo(room, verdict.why(), listener);
        OPEN.removeIf(LiveRoomGatedLookup::over);
        if (!OPEN.isEmpty()) return solo(room, "another lookup is already open", listener);
        LiveRoomGatedLookup gated = new LiveRoomGatedLookup(room, () -> gate(now(riders), relay().isPresent()), listener,
            () -> begin(room, riders, strength, listener, true));
        gated.inside(inside);
        LiveRoomFit fit = fit(aboard.get(0));
        // A dev run may be handed a ticket (LiveRoomTicket); otherwise the world fetches its own.
        Optional<String> handed = LiveRoomTicket.fromEnvironment();
        if (handed.isPresent()) {
            OPEN.add(gated);
            return gated.start((allowed, to) -> open(relay.get(), room, aboard, fit, strength, handed.get(),
                gated.isInside(), allowed, to));
        }
        // Only a player's own game can prove who they are, so the ticket is the host's.
        Optional<ServerPlayer> host = aboard.stream()
            .filter(rider -> rider.getServer() != null && rider.getServer().isSingleplayerOwner(rider.getGameProfile()))
            .findFirst();
        if (host.isEmpty()) return solo(room, "the world's host is not with the train", listener);
        OPEN.add(gated);
        return gated.start((allowed, to) -> {
            LiveRoomTicketedLookup ticketed = ticketed(relay.get(), room, riders, fit, strength, host.get(), gated, allowed, to);
            TICKETED.add(ticketed);
            return ticketed.start();
        });
    }

    /** The riders with the train at this moment. Nobody, when they cannot be read. */
    private static List<ServerPlayer> now(Supplier<List<ServerPlayer>> riders) {
        List<ServerPlayer> aboard = riders.get();
        return aboard == null ? List.of() : List.copyOf(aboard);
    }

    private static LiveRoomLookup solo(String room, String why, LiveRoomListener listener) {
        LOGGER.info("[DungeonTrain] Live room: not looking for room '{}', {}", room, why);
        Solo solo = new Solo(why);
        GATED.add(() -> listener.onLookup(solo));
        return solo;
    }

    /** Start the real lookup. Server thread. */
    private static LiveRoomLookup open(LiveRoomRelayAddress relay, String room, List<ServerPlayer> riders, LiveRoomFit fit,
                                       LiveRoomStrength strength, String ticket, boolean inside, BooleanSupplier allowed,
                                       LiveRoomListener listener) {
        if (connection == null) {
            connection = new LiveRoomConnection(relay);
            LOGGER.info("[DungeonTrain] Live room: link to the relay started");
        }
        return connection.lookup(new LiveRoomRequest(room, DungeonTrainNet.PROTOCOL_VERSION, fit, strength,
            riders.stream().map(ServerPlayer::getUUID).toList(), ticket, inside, allowed), listener);
    }

    /** What a room copy must match to fit this rider's world: its carriage size and its block list. */
    private static LiveRoomFit fit(ServerPlayer rider) {
        CarriageDims dims = DungeonTrainWorldData.get(rider.getServer().overworld()).dims();
        return new LiveRoomFit(dims.length(), dims.width(), dims.height(), blockList());
    }

    /**
     * {@link LiveRoomBlockList#hash} of every block this game knows. Worked out once: the block list
     * cannot change while the game runs.
     */
    private static int blockList() {
        Integer known = blockList;
        if (known != null) return known;
        List<String> lines = new ArrayList<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            Map<String, List<String>> properties = new HashMap<>();
            for (Property<?> property : block.getStateDefinition().getProperties()) {
                properties.put(property.getName(), valueNames(property));
            }
            lines.add(LiveRoomBlockList.line(BuiltInRegistries.BLOCK.getKey(block).toString(), properties));
        }
        int hash = LiveRoomBlockList.hash(lines);
        blockList = hash;
        return hash;
    }

    private static <T extends Comparable<T>> List<String> valueNames(Property<T> property) {
        return property.getPossibleValues().stream().map(property::getName).toList();
    }

    /** A lookup that fetches the host's ticket from the website relay, then looks, and keeps the ticket fresh. */
    private static LiveRoomTicketedLookup ticketed(LiveRoomRelayAddress relay, String room, Supplier<List<ServerPlayer>> riders,
                                                   LiveRoomFit fit, LiveRoomStrength strength, ServerPlayer host, LiveRoomGatedLookup gated,
                                                   BooleanSupplier allowed, LiveRoomListener listener) {
        String baseUrl = DungeonTrain.relayBaseUrl();
        UUID uuid = host.getUUID();
        String name = host.getGameProfile().getName();
        LiveRoomTicketFetcher.Proof proof = refused -> {
            if (refused != null) RelayOwnerProof.forgetRefused(baseUrl, uuid, refused);
            return RelayOwnerProof.obtain(host, baseUrl).thenApply(held -> held == null ? "" : held.serverId());
        };
        LiveRoomTicketedLookup.Link link = new LiveRoomTicketedLookup.Link() {
            @Override public LiveRoomLookup open(String ticket, LiveRoomListener to) {
                return LiveRooms.open(relay, room, now(riders), fit, strength, ticket, gated.isInside(), allowed, to);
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
        // The gate is asked again before a ticket is renewed and before any ticket is used.
        return new LiveRoomTicketedLookup(room, wanted -> fetcher.fetch(baseUrl, uuid, name, proof, wanted),
            gated::refusal, link, GATED::add, System::currentTimeMillis, listener);
    }

    /**
     * May these riders' world look right now? Which rule says no, if one does. The one gate: every
     * lookup and every match asks it again on each server tick, and nothing calls a relay without it.
     */
    public static LiveRoomGates.Verdict gate(List<ServerPlayer> riders) {
        return gate(riders, relay().isPresent());
    }

    private static LiveRoomGates.Verdict gate(List<ServerPlayer> riders, boolean relaySet) {
        return LiveRoomGates.check(OffRecordWorld.isApart(), relaySet, riders.stream()
            .map(rider -> new LiveRoomGates.Rider(ContentModeMirror.isKid(rider), NetworkConsentMirror.isGranted(rider),
                RunIntegrity.isCheated(rider)))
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
        if (!OPEN.isEmpty()) {
            // The gate first: a world that may no longer look renews no ticket this tick.
            OPEN.removeIf(LiveRoomGatedLookup::over);
            List.copyOf(OPEN).forEach(LiveRoomGatedLookup::tick);
        }
        if (!TICKETED.isEmpty()) {
            TICKETED.removeIf(LiveRoomTicketedLookup::over);
            List.copyOf(TICKETED).forEach(LiveRoomTicketedLookup::tick);
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        GATED.clear();
        OPEN.forEach(LiveRoomGatedLookup::cancel);
        OPEN.clear();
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

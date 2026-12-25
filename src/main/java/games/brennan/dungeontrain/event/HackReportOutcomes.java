package games.brennan.dungeontrain.event;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.chest.ChestReports;
import games.brennan.dungeontrain.chest.ChestWrites;
import games.brennan.dungeontrain.hack.HackItemNames;
import games.brennan.dungeontrain.hack.HackKeepMarks;
import games.brennan.dungeontrain.hack.HackOutcome;
import games.brennan.dungeontrain.hack.HackPolicyLink;
import games.brennan.dungeontrain.hack.HackRemovals;
import games.brennan.dungeontrain.hack.HackReplyLine;
import games.brennan.dungeontrain.hack.HackReports;
import games.brennan.dungeontrain.net.relay.RelayOutbox;
import games.brennan.dungeontrain.net.relay.RequestProof;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Brings Brennan's decisions on a player's hack reports back to them: on login and every
 * {@link #POLL_TICKS} while online, asks the relay's {@code /hacks/outcomes} for undelivered ones, says each in
 * chat once, and acks it. A "keep" decision marks the reported item wherever the
 * player can reach it (inventory, ender chest, open menu), now or when it turns up later ({@link HackKeepMarks}),
 * so its hacked label turns green "Hacked, Verified". A keep for an item only detected on the player (never
 * reported by them) marks it the same way, without a chat line. An outcome may carry Brennan's written reply
 * ({@link HackReplyLine}), shown under its verdict line; a reply-only one shows the reply alone.
 *
 * <p>The same answer carries the player's standing removal orders ({@link HackRemovals}), Brennan's and those of the
 * one-hour rule for items nobody reported: once a second every
 * ordered item they can reach is deleted, said in chat and recorded with the relay. Never off the record (Free
 * Play, Test worlds).</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class HackReportOutcomes {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String OUTCOMES_PATH = "/hacks/outcomes";
    static final String ACK_PATH = "/hacks/outcomes/ack";
    static final String REMOVED_PATH = "/hacks/removed";
    /** Five minutes. */
    static final int POLL_TICKS = 20 * 60 * 5;
    /** Removal orders lapse this long after the relay last gave them: three missed polls. */
    static final long ORDERS_LAPSE_MS = 15L * 60L * 1000L;

    private static final HttpClient HTTP = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(8))
        .build();

    /** How often remembered keep verdicts are checked against what each player can reach: once a second. */
    static final int KEEP_CHECK_TICKS = 20;

    private static int ticks;

    private HackReportOutcomes() {}

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) poll(player);
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        HackRemovals.forget(event.getEntity().getUUID());
        HackKeepMarks.forgetStanding(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % KEEP_CHECK_TICKS == 0) applyVerdicts(event.getServer());
        if (++ticks < POLL_TICKS) return;
        ticks = 0;
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) poll(player);
    }

    private static void applyVerdicts(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            try {
                int marked = HackKeepMarks.apply(player);
                if (marked > 0) {
                    LOGGER.info("[DungeonTrain] {} item(s) of {} marked verified from a keep",
                        marked, player.getGameProfile().getName());
                }
            } catch (RuntimeException ex) {
                LOGGER.warn("[DungeonTrain] hack keep check failed for {}: {}", player.getGameProfile().getName(), ex.toString());
            }
            try {
                if (!RunIntegrity.isOffRecord(player)) applyRemovals(player);
            } catch (RuntimeException ex) {
                LOGGER.warn("[DungeonTrain] hack removal check failed for {}: {}", player.getGameProfile().getName(), ex.toString());
            }
        }
    }

    /** Delete the ordered items {@code player} can reach, record each with the relay, and say so once per item. */
    static void applyRemovals(ServerPlayer player) {
        long now = System.currentTimeMillis();
        HackRemovals.Result result = HackRemovals.apply(player, now);
        if (result.removed().isEmpty()) return;
        RelayOutbox.get().runBatched(() -> {
            long ts = now;
            // The relay keeps one record per player, item and time, so two copies gone at once need their own times.
            for (HackRemovals.Removed r : result.removed()) {
                RelayOutbox.get().enqueue(REMOVED_PATH, removedBody(player.getUUID(), r, ts++), player.getUUID());
            }
        });
        if (result.enderChest()) {
            try {
                ChestWrites.checkpoint(player);
            } catch (RuntimeException | LinkageError e) {
                // ECP saves again at logout; this only makes the removal crash-proof sooner.
                LOGGER.warn("[DungeonTrain] hack removal: ECP checkpoint failed: {}", e.toString());
            }
        }
        Set<Long> said = new HashSet<>();
        for (HackRemovals.Removed r : result.removed()) {
            LOGGER.info("[DungeonTrain] Removed {} x{} from {} (hack incident {})", r.name().getString(), r.count(),
                player.getGameProfile().getName(), r.order().incidentId());
            if (!said.add(r.order().incidentId())) continue;
            player.sendSystemMessage(Component.translatable(r.order().messageKey(), r.name())
                .withStyle(ChatFormatting.GRAY).append(" ").append(HackPolicyLink.link()));
        }
    }

    static String removedBody(UUID player, HackRemovals.Removed r, long ts) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", player.toString().replace("-", ""));
        body.addProperty("ts", ts);
        body.addProperty("incidentId", r.order().incidentId());
        body.addProperty("count", r.count());
        body.addProperty("snbt", r.snbt());
        return body.toString();
    }

    public static void poll(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        UUID uuid = player.getUUID();
        String base = DungeonTrain.relayBaseUrl();
        RequestProof.obtainOrVoucher(uuid, base).thenAccept(proof -> poll(server, uuid, base, proof));
    }

    /** The GET for one player's undelivered outcomes. */
    static HttpRequest request(UUID uuid, String base, SharedCarriageClient.OwnerProof proof) {
        String url = base + OUTCOMES_PATH + "?uuid="
            + URLEncoder.encode(uuid.toString().replace("-", ""), StandardCharsets.UTF_8)
            // This mod shows reply-only outcomes; the relay holds them back from mods that can't.
            + "&replies=1"
            // ...and outcomes for items only detected on the player (applied silently); held back from older mods.
            + "&detected=1"
            // ...and the items to take off them.
            + "&removals=1"
            // ...the one-hour rule's among them: this mod warns about it, and this ask counts as play time.
            + "&autoremove=1"
            // ...and every keep standing for them, marked in whatever world the item turns up.
            + "&keeps=1"
            // ...and whether a chest changed outside its screen is put back or only told about.
            + "&guard=1";
        return RequestProof.addTo(HttpRequest.newBuilder(URI.create(url)), proof)
            .timeout(Duration.ofSeconds(10))
            .header("Accept", "application/json")
            .GET()
            .build();
    }

    private static void poll(MinecraftServer server, UUID uuid, String base, SharedCarriageClient.OwnerProof proof) {
        try {
            HTTP.sendAsync(request(uuid, base, proof), HttpResponse.BodyHandlers.ofString()).whenComplete((resp, err) -> {
                if (err != null || resp == null || resp.statusCode() / 100 != 2) return;
                List<HackOutcome> outcomes;
                List<HackRemovals.Order> removals;
                List<HackKeepMarks.Keep> keeps;
                Optional<Boolean> chestReportOnly;
                try {
                    if (!HackOutcome.isReply(resp.body())) return;
                    HackReports.markRelayLive();
                    outcomes = HackOutcome.parse(resp.body());
                    removals = HackRemovals.parse(resp.body());
                    keeps = HackKeepMarks.parse(resp.body());
                    chestReportOnly = ChestReports.readMode(resp.body(), uuid, System.currentTimeMillis());
                } catch (RuntimeException ex) {
                    LOGGER.debug("[DungeonTrain] hack outcomes parse failed: {}", ex.toString());
                    return;
                }
                server.execute(() -> {
                    ServerPlayer online = server.getPlayerList().getPlayer(uuid);
                    if (online == null) return;
                    HackReports.offerHeld(online);
                    chestReportOnly.ifPresent(only -> ChestReports.setReportOnly(uuid, only));
                    HackRemovals.set(uuid, removals, System.currentTimeMillis() + ORDERS_LAPSE_MS);
                    HackKeepMarks.setStanding(uuid, keeps, System.currentTimeMillis() + ORDERS_LAPSE_MS);
                    // An earlier keep still waiting for its item must not protect what is now to be removed.
                    for (HackRemovals.Order order : removals) HackKeepMarks.forget(online, order.fingerprint());
                    if (!outcomes.isEmpty()) deliver(online, outcomes);
                });
            });
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] hack outcomes request failed to start: {}", t.toString());
        }
    }

    static void deliver(ServerPlayer player, List<HackOutcome> outcomes) {
        JsonArray ids = new JsonArray();
        // One verdict line per kind of verdict, naming every item it covers: a batch report reads as one line.
        Map<String, List<String>> verdicts = new LinkedHashMap<>();
        List<MutableComponent> replies = new ArrayList<>();
        for (HackOutcome o : outcomes) {
            int marked = o.keep() ? markVerified(player, o) : 0;
            // A detected item's player never reported anything: the label turning green is the whole message.
            if (!o.isReplyOnly() && !o.detected()) {
                verdicts.computeIfAbsent(verdictKey(o.keep(), marked), k -> new ArrayList<>()).add(o.itemName());
            }
            if (!o.detected()) HackReplyLine.of(o).ifPresent(replies::add);
            LOGGER.info("[DungeonTrain] Hack report outcome {} ({}) for {}; {} item(s) marked verified",
                o.id(), o.decision(), player.getGameProfile().getName(), marked);
            ids.add(o.id());
        }
        verdicts.forEach((key, names) -> player.sendSystemMessage(verdictLine(key, names)));
        replies.forEach(player::sendSystemMessage);
        JsonObject ack = new JsonObject();
        ack.addProperty("uuid", player.getUUID().toString().replace("-", ""));
        ack.add("ids", ids);
        RelayOutbox.get().enqueue(ACK_PATH, ack.toString());
    }

    static String verdictKey(boolean keep, int marked) {
        return !keep ? "chat.dungeontrain.hack_report.outcome_reviewed"
            : marked > 0 ? "chat.dungeontrain.hack_report.outcome_keep"
            : "chat.dungeontrain.hack_report.outcome_keep_later";
    }

    /**
     * The verdict line for {@code key}, naming {@code names} ({@link HackItemNames}): {@code <key>_item} for one,
     * {@code <key>_items} for several. With no names (an older relay) the line says the verdict alone, as before.
     */
    static MutableComponent verdictLine(String key, List<String> names) {
        String list = HackItemNames.list(names);
        boolean keep = !key.endsWith("outcome_reviewed");
        MutableComponent line = list.isEmpty() ? Component.translatable(key)
            : Component.translatable(key + (names.size() > 1 ? "_items" : "_item"), Component.literal(list));
        return line.withStyle(keep ? ChatFormatting.GREEN : ChatFormatting.GRAY).append(" ").append(HackPolicyLink.link());
    }

    /**
     * Mark the outcome's item wherever the player can reach it now, and remember the verdict so the item is
     * marked when it turns up later (it may be in a placed chest or box now). Returns how many were marked.
     */
    static int markVerified(ServerPlayer player, HackOutcome o) {
        if (o.fingerprint().isEmpty()) return 0;
        HackKeepMarks.Keep keep = new HackKeepMarks.Keep(o.fingerprint(), o.incidentId());
        int marked = HackKeepMarks.markReachable(player, keep);
        if (marked == 0) HackKeepMarks.remember(player, keep);
        return marked;
    }
}

package games.brennan.dungeontrain.event;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.hack.HackKeepMarks;
import games.brennan.dungeontrain.hack.HackOutcome;
import games.brennan.dungeontrain.hack.HackPolicyLink;
import games.brennan.dungeontrain.hack.HackReplyLine;
import games.brennan.dungeontrain.hack.HackReports;
import games.brennan.dungeontrain.net.relay.RelayOutbox;
import games.brennan.dungeontrain.net.relay.RequestProof;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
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
import java.util.List;
import java.util.UUID;

/**
 * Brings Brennan's decisions on a player's hack reports back to them: on login and every
 * {@link #POLL_TICKS} while online, asks the relay's {@code /hacks/outcomes} for undelivered ones, says each in
 * chat once, and acks it. A "keep" decision marks the reported item wherever the
 * player can reach it (inventory, ender chest, open menu), now or when it turns up later ({@link HackKeepMarks}),
 * so its hacked label turns green "Hacked, Verified". A keep for an item only detected on the player (never
 * reported by them) marks it the same way, without a chat line. An outcome may carry Brennan's written reply
 * ({@link HackReplyLine}), shown under its verdict line; a reply-only one shows the reply alone.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class HackReportOutcomes {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String OUTCOMES_PATH = "/hacks/outcomes";
    static final String ACK_PATH = "/hacks/outcomes/ack";
    /** Five minutes. */
    static final int POLL_TICKS = 20 * 60 * 5;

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
    public static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % KEEP_CHECK_TICKS == 0) applyKeeps(event.getServer());
        if (++ticks < POLL_TICKS) return;
        ticks = 0;
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) poll(player);
    }

    private static void applyKeeps(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            try {
                int marked = HackKeepMarks.apply(player);
                if (marked > 0) {
                    LOGGER.info("[DungeonTrain] {} item(s) of {} marked verified from a remembered keep",
                        marked, player.getGameProfile().getName());
                }
            } catch (RuntimeException ex) {
                LOGGER.warn("[DungeonTrain] hack keep check failed for {}: {}", player.getGameProfile().getName(), ex.toString());
            }
        }
    }

    public static void poll(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        UUID uuid = player.getUUID();
        String base = DungeonTrain.relayBaseUrl();
        RequestProof.obtain(uuid, base).thenAccept(proof -> poll(server, uuid, base, proof));
    }

    /** The GET for one player's undelivered outcomes. */
    static HttpRequest request(UUID uuid, String base, SharedCarriageClient.OwnerProof proof) {
        String url = base + OUTCOMES_PATH + "?uuid="
            + URLEncoder.encode(uuid.toString().replace("-", ""), StandardCharsets.UTF_8)
            // This mod shows reply-only outcomes; the relay holds them back from mods that can't.
            + "&replies=1"
            // ...and outcomes for items only detected on the player (applied silently); held back from older mods.
            + "&detected=1";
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
                try {
                    if (!HackOutcome.isReply(resp.body())) return;
                    HackReports.markRelayLive();
                    outcomes = HackOutcome.parse(resp.body());
                } catch (RuntimeException ex) {
                    LOGGER.debug("[DungeonTrain] hack outcomes parse failed: {}", ex.toString());
                    return;
                }
                server.execute(() -> {
                    ServerPlayer online = server.getPlayerList().getPlayer(uuid);
                    if (online == null) return;
                    HackReports.offerHeld(online);
                    if (!outcomes.isEmpty()) deliver(online, outcomes);
                });
            });
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] hack outcomes request failed to start: {}", t.toString());
        }
    }

    static void deliver(ServerPlayer player, List<HackOutcome> outcomes) {
        JsonArray ids = new JsonArray();
        for (HackOutcome o : outcomes) {
            int marked = o.keep() ? markVerified(player, o) : 0;
            // A detected item's player never reported anything: the label turning green is the whole message.
            if (!o.isReplyOnly() && !o.detected()) {
                String key = !o.keep() ? "chat.dungeontrain.hack_report.outcome_reviewed"
                    : marked > 0 ? "chat.dungeontrain.hack_report.outcome_keep"
                    : "chat.dungeontrain.hack_report.outcome_keep_later";
                player.sendSystemMessage(Component.translatable(key).withStyle(o.keep() ? ChatFormatting.GREEN : ChatFormatting.GRAY)
                    .append(" ").append(HackPolicyLink.link()));
            }
            if (!o.detected()) HackReplyLine.of(o).ifPresent(player::sendSystemMessage);
            LOGGER.info("[DungeonTrain] Hack report outcome {} ({}) for {}; {} item(s) marked verified",
                o.id(), o.decision(), player.getGameProfile().getName(), marked);
            ids.add(o.id());
        }
        JsonObject ack = new JsonObject();
        ack.addProperty("uuid", player.getUUID().toString().replace("-", ""));
        ack.add("ids", ids);
        RelayOutbox.get().enqueue(ACK_PATH, ack.toString());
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

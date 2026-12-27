package games.brennan.dungeontrain.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.discordpresence.config.DiscordPresenceClientConfig;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.market.MarketKeys;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.MarketKeyPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Gets the secret for this player's unproven Riding Trader account and hands it to the server they play
 * on ({@link MarketKeyPacket}). Unproven accounts are the ones a server trades as for its players (a
 * dedicated server, a LAN guest); without a secret anyone could act on one by naming the uuid.
 *
 * <p>Only this client can get it: it proves to the relay, through Mojang's session server, that it is
 * the signed-in account behind the uuid (the same proof as {@code RelayOwnerProof}), and the relay
 * answers with the account's secret, the same one every time. Nothing is stored: it is fetched again at
 * each login, so a new computer or a reinstall just works. Needs network consent and a Microsoft
 * account; without either, nothing is sent and the account stays as it was. Not used in singleplayer,
 * where the host trades as their proven account.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class MarketKeyClient {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int CHECK_TICKS = 100;
    /** After a failed attempt, wait this long before the next (5 minutes of client ticks). */
    private static final int RETRY_TICKS = 20 * 60 * 5;
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

    private enum State { IDLE, FETCHING, SENT }

    private static volatile State state = State.IDLE;
    private static int ticks;
    private static int waitUntil;

    private MarketKeyClient() {}

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        state = State.IDLE;
        waitUntil = 0;
        ticks = 0;
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        state = State.IDLE;
    }

    /** Waits for consent (it may be granted mid-session), then fetches once per connection. */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (++ticks % CHECK_TICKS != 0 || state != State.IDLE || ticks < waitUntil) return;
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.getConnection() == null || mc.getSingleplayerServer() != null) return;
            if (!DiscordPresenceClientConfig.isGranted()) return;
            User user = mc.getUser();
            if (user == null || user.getType() != User.Type.MSA) return;
            state = State.FETCHING;
            fetch(user.getProfileId(), user.getName(), DungeonTrain.relayBaseUrl()).thenAccept(secret -> {
                if (MarketKeys.wellFormed(secret)) {
                    Minecraft.getInstance().execute(() -> send(secret));
                } else {
                    waitUntil = ticks + RETRY_TICKS;
                    state = State.IDLE;
                }
            });
        } catch (Throwable t) {
            state = State.IDLE;
            waitUntil = ticks + RETRY_TICKS;
            LOGGER.debug("[DungeonTrain] Market key: {}", t.toString());
        }
    }

    private static void send(String secret) {
        try {
            if (Minecraft.getInstance().getConnection() == null) {
                state = State.IDLE;
                return;
            }
            DungeonTrainNet.sendToServer(new MarketKeyPacket(secret));
            state = State.SENT;
        } catch (Throwable t) {
            state = State.IDLE;
            waitUntil = ticks + RETRY_TICKS;
        }
    }

    /** Prove to the relay that this client is {@code uuid}, and get the account secret; "" on any failure. */
    static CompletableFuture<String> fetch(UUID uuid, String name, String baseUrl) {
        String uuid32 = uuid.toString().replace("-", "");
        return OwnerProofJoin.prove(uuid, baseUrl).thenApplyAsync(serverId -> {
            if (serverId == null || serverId.isEmpty()) return "";
            JsonObject body = new JsonObject();
            body.addProperty("uuid", uuid32);
            body.addProperty("name", name);
            body.addProperty("mode", "ranked");
            body.addProperty("serverId", serverId);
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/market/unproven-key"))
                    .timeout(Duration.ofSeconds(12))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                    .build();
                HttpResponse<String> res = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
                if (res.statusCode() == 403) {
                    // The relay refused this proof (a pass whose chain ended, or a rotated key): prove afresh next time.
                    games.brennan.dungeontrain.net.relay.OwnerProofPass.shared().refused(baseUrl, uuid, serverId);
                }
                if (res.statusCode() != 200) return "";
                JsonObject o = JsonParser.parseString(res.body()).getAsJsonObject();
                return o.has("secret") ? o.get("secret").getAsString() : "";
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return "";
            } catch (Exception e) {
                LOGGER.debug("[DungeonTrain] Market key fetch failed: {}", e.toString());
                return "";
            }
        }).exceptionally(t -> "");
    }
}

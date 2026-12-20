package games.brennan.dungeontrain.trainperks;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.VersionInfo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Asks the relay whether this version has perks: {@code GET /perks/live?dt=<version>} →
 * {@code {"ok":true,"live":true|false}}. Anonymous (the version and nothing else), so like the approved-mod
 * list it runs whatever the network-consent setting. Asked at the title screen and as a world or server
 * starts, which waits a moment for the answer and then keeps it ({@link PerksLaunch#latch}).
 *
 * <p>Off-thread and no-throw: any failure leaves the last answer standing ({@link PerksLiveAnswer}).</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PerksLiveFetcher {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** How long an answer is good for before the next title screen or world start asks again. */
    static final long TTL_MS = 60_000L;
    /** The longest a starting world waits for the answer. */
    private static final long START_WAIT_MS = 3_000L;

    // HTTP/1.1 pinned for local http:// relays, as in ApprovedModListFetcher.
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private static volatile long askedAt;
    private static volatile CompletableFuture<Void> pending = CompletableFuture.completedFuture(null);

    private PerksLiveFetcher() {}

    /** Ask unless it was asked within the last minute. Returns at once. */
    public static synchronized void refresh() {
        if (PerksLaunch.LAUNCHED || PerksLiveAnswer.devOverride() != null) return;
        long now = System.currentTimeMillis();
        if (askedAt != 0L && now - askedAt < TTL_MS) return;
        String query = query(VersionInfo.VERSION);
        if (query == null) return;
        askedAt = now;
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(DungeonTrain.relayBaseUrl() + "/perks/live" + query))
                    .timeout(Duration.ofSeconds(10))
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            pending = HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                    .handle((resp, err) -> {
                        settle(err == null ? resp.statusCode() : 0, err == null ? resp.body() : null);
                        return null;
                    });
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] live switches: request failed to start: {}", t.toString());
        }
    }

    private static void settle(int status, String body) {
        Boolean live = status / 100 == 2 ? parse(body) : null;
        if (live == null) {
            LOGGER.debug("[DungeonTrain] live switches: no answer (HTTP {})", status);
            return;
        }
        PerksLiveAnswer.accept(live);
    }

    /** {@code ?dt=<version>}, or null when this build's version is unknown and there is nothing to ask. */
    static String query(String version) {
        String v = version == null ? "" : version.trim();
        if (v.isEmpty() || !Character.isDigit(v.charAt(0))) return null;
        return "?dt=" + URLEncoder.encode(v, StandardCharsets.UTF_8);
    }

    /** The relay's answer; null when the body isn't one. */
    static Boolean parse(String body) {
        if (body == null || body.isBlank()) return null;
        try {
            JsonElement root = JsonParser.parseString(body);
            if (!root.isJsonObject()) return null;
            JsonObject o = root.getAsJsonObject();
            JsonElement live = o.get("live");
            if (live == null || !live.isJsonPrimitive() || !live.getAsJsonPrimitive().isBoolean()) return null;
            return live.getAsBoolean();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Before any level loads or player joins: get the freshest answer there is, then keep it for this world. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        refresh();
        boolean early = startsEarly(event.getServer());
        if (!early && !PerksLaunch.released()) {
            try {
                pending.get(START_WAIT_MS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                LOGGER.debug("[DungeonTrain] live switches: starting without an answer: {}", e.toString());
            }
        }
        PerksLaunch.latch(early);
        if (PerksLaunch.live()) LOGGER.info("[DungeonTrain] perks are live in this world");
    }

    /** Does the player whose world this is have perks before the launch ({@link EarlyPerks})? */
    private static boolean startsEarly(MinecraftServer server) {
        GameProfile owner = server.getSingleplayerProfile();
        String levelId = server.getWorldPath(LevelResource.ROOT).normalize().getFileName().toString();
        return EarlyPerks.onWorldStart(levelId, owner == null ? null : owner.getId());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onServerStopped(ServerStoppedEvent event) {
        PerksLaunch.unlatch();
    }
}

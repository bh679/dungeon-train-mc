package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.backup.PlayerProgressSnapshot;
import games.brennan.dungeontrain.client.VersionInfo;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Asks the relay for a player's combined advancement list ({@code POST /progress/head}, dp-relay
 * {@code player-progress-head.js}), for {@link games.brennan.dungeontrain.player.ProgressFollow}: what
 * they finished in their own games on any computer. Off-thread, one try: it runs again at the next
 * login. An older relay's 404, a failure or a malformed answer is simply nothing.
 */
public final class ProgressHeadClient {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);
    /** The relay's own limit for a progress block, with room for the wrapper. */
    static final int MAX_ANSWER_CHARS = 512 * 1024;

    private ProgressHeadClient() {}

    /** {@code found} runs on the HTTP thread, only when the relay holds advancements for {@code player}. */
    public static void fetch(UUID player, Consumer<Map<String, PlayerProgressSnapshot.Advancements>> found) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(DungeonTrain.relayBaseUrl() + "/progress/head"))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body(player).toString(), StandardCharsets.UTF_8))
                    .build();
            HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                    .whenComplete((resp, err) -> {
                        try {
                            if (err != null) {
                                LOGGER.info("[DungeonTrain] progress list failed: {}", err.toString());
                                return;
                            }
                            if (resp.statusCode() / 100 != 2) {
                                LOGGER.info("[DungeonTrain] progress list -> HTTP {}", resp.statusCode());
                                return;
                            }
                            Map<String, PlayerProgressSnapshot.Advancements> list = parse(resp.body());
                            if (!list.isEmpty()) found.accept(list);
                        } catch (Throwable t) {
                            LOGGER.info("[DungeonTrain] progress list answer failed: {}", t.toString());
                        }
                    });
        } catch (Throwable t) {
            LOGGER.info("[DungeonTrain] progress list failed to start: {}", t.toString());
        }
    }

    static JsonObject body(UUID player) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", player.toString().replace("-", ""));
        body.addProperty("modVersion", VersionInfo.VERSION);
        return body;
    }

    /** {@code {ok:true, progress:{…}}} → its advancement profiles; anything else → none. Throws on text that isn't JSON. */
    static Map<String, PlayerProgressSnapshot.Advancements> parse(String body) {
        if (body == null || body.length() > MAX_ANSWER_CHARS) return Map.of();
        JsonElement root = JsonParser.parseString(body);
        if (!root.isJsonObject()) return Map.of();
        JsonObject o = root.getAsJsonObject();
        if (!o.has("ok") || !o.get("ok").isJsonPrimitive() || !o.get("ok").getAsBoolean()) return Map.of();
        PlayerProgressSnapshot progress = PlayerProgressSnapshot.parse(o.get("progress"));
        return progress == null ? Map.of() : progress.advancements();
    }
}

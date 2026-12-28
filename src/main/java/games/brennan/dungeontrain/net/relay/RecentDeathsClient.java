package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.discord.DeathKind;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Fetches the most recent deaths of all players, newest first, for a graveyard's gravestones
 * ({@code portal/RecentDeaths}).
 *
 * <p>The request names a count and nothing else — not the asking player, not their world. Mirrors
 * {@link DeathSkinClient}: same HTTP/1.1 pin, no-throw throughout, and the callback fires on the HTTP
 * completion thread. Unlike it, a failed fetch does call back, with null, so the caller can ask again.</p>
 */
public final class RecentDeathsClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final java.net.http.HttpClient HTTP = java.net.http.HttpClient.newBuilder()
            .version(java.net.http.HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(8))
            .build();

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    /** The most deaths asked for, and the most read from an answer. */
    public static final int MAX_DEATHS = 1000;

    private RecentDeathsClient() {}

    /** One life: whose, when it began and ended (ms since 1970), and how it ended. */
    public record Death(String name, long start, long end, DeathKind kind) {}

    /** Fetch the list off-thread; {@code callback} gets it, or null when that failed. */
    public static void fetch(Consumer<List<Death>> callback) {
        try {
            HttpRequest req = HttpRequest.newBuilder(
                            URI.create(DungeonTrain.relayBaseUrl() + "/deaths/recent?limit=" + MAX_DEATHS))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                    .whenComplete((resp, err) -> callback.accept(read(resp, err)));
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] recent deaths request failed to start: {}", t.toString());
            callback.accept(null);
        }
    }

    private static List<Death> read(HttpResponse<String> resp, Throwable err) {
        try {
            if (err != null || resp.statusCode() / 100 != 2) {
                LOGGER.debug("[DungeonTrain] recent deaths fetch failed: {}",
                        err != null ? err.toString() : "HTTP " + resp.statusCode());
                return null;
            }
            return parse(resp.body());
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] recent deaths parse failed: {}", t.toString());
            return null;
        }
    }

    /**
     * Parse {@code {ok:true, deaths:[{name, start, end, kind}]}}, or null when malformed. An entry with
     * an unusable name or times is dropped; an unknown kind (a newer relay) reads as killed.
     */
    static List<Death> parse(String body) {
        JsonElement root = JsonParser.parseString(body);
        if (!root.isJsonObject()) return null;
        JsonObject o = root.getAsJsonObject();
        if (!o.has("ok") || !o.get("ok").getAsBoolean()) return null;
        if (!o.has("deaths") || !o.get("deaths").isJsonArray()) return null;

        List<Death> out = new ArrayList<>();
        for (JsonElement el : o.getAsJsonArray("deaths")) {
            if (out.size() >= MAX_DEATHS) break;
            Death death = el.isJsonObject() ? parseOne(el.getAsJsonObject()) : null;
            if (death != null) out.add(death);
        }
        return List.copyOf(out);
    }

    private static Death parseOne(JsonObject e) {
        for (String key : List.of("name", "start", "end", "kind")) {
            if (!e.has(key) || !e.get(key).isJsonPrimitive()) return null;
        }
        if (!e.getAsJsonPrimitive("start").isNumber() || !e.getAsJsonPrimitive("end").isNumber()) return null;
        String name = e.get("name").getAsString();
        long start = e.get("start").getAsLong();
        long end = e.get("end").getAsLong();
        if (!games.brennan.dungeonperks.perks.util.HeadProfiles.isPlayerName(name)) return null;
        if (start <= 0L || end < start) return null;
        DeathKind kind = DeathKind.byId(e.get("kind").getAsString()).orElse(DeathKind.KILLED);
        return kind == DeathKind.LEFT ? null : new Death(name, start, end, kind);
    }
}

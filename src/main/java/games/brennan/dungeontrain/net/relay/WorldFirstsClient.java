package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.loot.VaultFindReportQueue;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * The relay's two record books, read for the Archive Bot's world firsts boards
 * ({@code GET /advancements/firsts}, {@code GET /vault-finds/firsts}), and the report that a player
 * was seen carrying a number 1 vault find ({@code POST /vault-finds/holder}) or that something happened to one ({@code POST /vault-finds/event}). All off-thread; a failure
 * or an older relay's 404 is dropped, so a board simply stays as it was.
 */
public final class WorldFirstsClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    // Pin HTTP/1.1 for local cleartext testing — see BookStatsClient for the rationale.
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    private WorldFirstsClient() {}

    /** {@code done} gets the answer's body on the HTTP thread, or null when there was no good answer. */
    public static void advancementFirsts(Consumer<String> done) {
        get("/advancements/firsts", done);
    }

    /** As {@link #advancementFirsts}, for the number 1 vault finds. */
    public static void itemFirsts(Consumer<String> done) {
        get("/vault-finds/firsts", done);
    }

    /** As {@link #advancementFirsts}, for every find of one item ({@code GET /vault-finds/item}). */
    public static void itemFinds(String itemId, Consumer<String> done) {
        get("/vault-finds/item?itemId=" + java.net.URLEncoder.encode(itemId, StandardCharsets.UTF_8), done);
    }

    /** As {@link #advancementFirsts}, for what happened to the number 1 of one item ({@code GET /vault-finds/history}). */
    public static void itemHistory(String itemId, Consumer<String> done) {
        get("/vault-finds/history?itemId=" + java.net.URLEncoder.encode(itemId, StandardCharsets.UTF_8), done);
    }

    private static void get(String path, Consumer<String> done) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(DungeonTrain.relayBaseUrl() + path))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                    .whenComplete((resp, err) -> {
                        boolean good = err == null && resp.statusCode() / 100 == 2;
                        if (!good) {
                            LOGGER.debug("[DungeonTrain] world firsts {} failed: {}", path,
                                    err != null ? err.toString() : "HTTP " + resp.statusCode());
                        }
                        finish(done, good ? resp.body() : null, path);
                    });
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] world firsts {} failed to start: {}", path, t.toString());
            finish(done, null, path);
        }
    }

    private static void finish(Consumer<String> done, String body, String path) {
        try {
            done.accept(body);
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] world firsts {} answer failed: {}", path, t.toString());
        }
    }

    /** Fire-and-forget: {@code player} is carrying the number 1 of {@code itemId}. */
    public static void reportHolder(UUID player, String name, String itemId) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(DungeonTrain.relayBaseUrl() + "/vault-finds/holder"))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(holderBody(player, name, itemId).toString(), StandardCharsets.UTF_8))
                    .build();
            HTTP.sendAsync(req, HttpResponse.BodyHandlers.discarding())
                    .whenComplete((resp, err) -> {
                        if (err != null) LOGGER.debug("[DungeonTrain] vault-find holder failed: {}", err.toString());
                        else if (resp.statusCode() / 100 != 2) LOGGER.debug("[DungeonTrain] vault-find holder -> HTTP {}", resp.statusCode());
                    });
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] vault-find holder request failed to start: {}", t.toString());
        }
    }

    /**
     * Something happened to the number 1 of {@code report}'s item ({@code POST /vault-finds/event}). {@code done} gets the
     * HTTP status on the HTTP thread, or 0 when there was no answer.
     */
    public static void reportEvent(VaultFindReportQueue.Report report, long now, IntConsumer done) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(DungeonTrain.relayBaseUrl() + "/vault-finds/event"))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(eventBody(report, now).toString(), StandardCharsets.UTF_8))
                    .build();
            HTTP.sendAsync(req, HttpResponse.BodyHandlers.discarding())
                    .whenComplete((resp, err) -> {
                        int status = err != null ? 0 : resp.statusCode();
                        if (status / 100 != 2) {
                            LOGGER.debug("[DungeonTrain] vault-find event failed: {}", err != null ? err.toString() : "HTTP " + status);
                        }
                        done.accept(status);
                    });
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] vault-find event request failed to start: {}", t.toString());
            done.accept(0);
        }
    }

    static JsonObject eventBody(VaultFindReportQueue.Report report, long now) {
        JsonObject body = new JsonObject();
        body.addProperty("itemId", report.itemId());
        body.addProperty("serial", 1);
        body.addProperty("eventId", report.id().toString());
        body.addProperty("kind", report.kind().wire());
        body.addProperty("agoMs", Math.max(0L, now - report.at()));
        if (report.claim() != null) body.addProperty("claimId", report.claim().toString());
        if (report.who() != null) {
            body.addProperty("uuid", report.who().toString());
            body.addProperty("name", report.name());
        }
        return body;
    }

    static JsonObject holderBody(UUID player, String name, String itemId) {
        JsonObject body = new JsonObject();
        body.addProperty("itemId", itemId);
        body.addProperty("serial", 1);
        body.addProperty("uuid", player.toString());
        body.addProperty("name", name);
        return body;
    }
}

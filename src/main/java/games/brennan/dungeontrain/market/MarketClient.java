package games.brennan.dungeontrain.market;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * HTTP to the relay's {@code /market/*} routes.
 *
 * <p>Every MUTATION runs on one thread, one at a time, and takes its ledger counter on that thread just
 * before it is sent. The relay closes a world whose counter fails to rise, so two calls racing (or a
 * retry overtaking a newer call) would close a perfectly good world. Reads run on the shared HTTP pool.
 * A retry always takes a NEW counter and keeps its idempotency key: the relay answers a repeated key
 * before it looks at the counter.</p>
 */
public final class MarketClient {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Duration TIMEOUT = Duration.ofSeconds(12);
    private static final int MAX_BODY_CHARS = 2_000_000; // a claim answer: up to ~900 KB of blobs, JSON-escaped inside `signed`

    private static final HttpClient HTTP = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(8))
        .build();

    /** A relay answer. {@code status} 0 = never reached the relay (retry later). */
    public record Reply(int status, JsonObject json) {
        public boolean ok() {
            return status == 200 && json != null && !json.has("error");
        }

        /** Transport failure or 5xx/429: the request may or may not have landed; retry with the same key. */
        public boolean retryable() {
            return status == 0 || status == 429 || status >= 500;
        }

        public String error() {
            if (json != null && json.has("error")) return json.get("error").getAsString();
            return status == 0 ? "unreachable" : "http_" + status;
        }

        public boolean worldClosed() {
            return "world_closed".equals(error());
        }
    }

    private final Supplier<String> baseUrl;
    private final MarketLedger ledger;
    private final ExecutorService mutations;

    public MarketClient(Supplier<String> baseUrl, MarketLedger ledger) {
        this.baseUrl = baseUrl;
        this.ledger = ledger;
        this.mutations = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "DungeonTrain-market");
            t.setDaemon(true);
            return t;
        });
    }

    public MarketLedger ledger() {
        return ledger;
    }

    /** A read (browse, listing, box, heartbeat, report): no counter, no ordering. */
    public CompletableFuture<Reply> read(String sub, JsonObject body) {
        return CompletableFuture.supplyAsync(() -> send(sub, body));
    }

    /** A mutation: ordered, counted, and closes the ledger if the relay says this world is a backup. */
    public CompletableFuture<Reply> mutate(String sub, JsonObject body) {
        return CompletableFuture.supplyAsync(() -> {
            long counter = ledger.next();
            if (counter < 0) return new Reply(200, error("world_closed"));
            JsonObject b = body.deepCopy();
            JsonObject world = new JsonObject();
            world.addProperty("id", ledger.worldId());
            world.addProperty("counter", counter);
            b.add("world", world);
            Reply r = send(sub, b);
            if (r.worldClosed()) {
                LOGGER.warn("[DungeonTrain] Market: the relay says this world is an older copy; market closed here");
                ledger.markClosed();
            }
            return r;
        }, mutations);
    }

    public void shutdown() {
        mutations.shutdown();
    }

    private Reply send(String sub, JsonObject body) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl.get() + sub))
                .timeout(TIMEOUT)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();
            HttpResponse<String> res = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            return new Reply(res.statusCode(), parse(res.body()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Reply(0, null);
        } catch (Exception e) {
            LOGGER.debug("[DungeonTrain] Market {} failed: {}", sub, e.toString());
            return new Reply(0, null);
        }
    }

    static JsonObject parse(String body) {
        if (body == null || body.isEmpty() || body.length() > MAX_BODY_CHARS) return null;
        try {
            JsonElement e = JsonParser.parseString(body);
            return e.isJsonObject() ? e.getAsJsonObject() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    static JsonObject error(String code) {
        JsonObject o = new JsonObject();
        o.addProperty("error", code);
        return o;
    }
}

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
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * HTTP to the relay's {@code /market/*} routes.
 *
 * <p>Every MUTATION runs on one thread, one at a time, and takes its ledger counter on that thread just
 * before it is sent. The relay closes a world whose counter fails to rise, so two calls racing (or a
 * retry overtaking a newer call) would close a perfectly good world. Reads run on their own small pool
 * (never the common ForkJoinPool, which a 12 s wait would starve). Both queues are bounded: a request
 * that doesn't fit answers at once as unreachable ({@code status 0}, retryable), so escrowed items
 * simply stay in escrow for the next retry.
 * A retry always takes a NEW counter and keeps its idempotency key: the relay answers a repeated key
 * before it looks at the counter.</p>
 */
public final class MarketClient {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Duration TIMEOUT = Duration.ofSeconds(12);
    private static final int MAX_BODY_CHARS = 2_000_000; // a claim answer: up to ~900 KB of blobs, JSON-escaped inside `signed`
    static final int READ_THREADS = 2;
    static final int READ_QUEUE = 32;
    static final int MUTATION_QUEUE = 64;
    /** Calls one player may have queued or running on either pool, so no one player can fill a shared queue. */
    static final int PER_PLAYER = 8;

    private static final HttpClient HTTP = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(8))
        .build();

    /** A relay answer. {@code status} 0 = never reached the relay (retry later). */
    public record Reply(int status, JsonObject json) {
        public boolean ok() {
            return status == 200 && json != null && !json.has("error");
        }

        /**
         * Whether to send the request again with the same key. Only an answer (200) or a plain refusal of
         * the request itself (400, 409, 413) settles it; anything else leaves it to be tried again.
         */
        public boolean retryable() {
            return status != 200 && status != 400 && status != 409 && status != 413;
        }

        /** The relay no longer accepts the sign-in proof this call carried; a fresh one would be. */
        public boolean notProven() {
            return status == 403 && "not_proven".equals(error());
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
    private final ExecutorService reads;
    private final PlayerCallCap perPlayer = new PlayerCallCap(PER_PLAYER);

    public MarketClient(Supplier<String> baseUrl, MarketLedger ledger) {
        this.baseUrl = baseUrl;
        this.ledger = ledger;
        this.mutations = bounded("DungeonTrain-market", 1, MUTATION_QUEUE);
        this.reads = bounded("DungeonTrain-market-read", READ_THREADS, READ_QUEUE);
    }

    /** A fixed pool of daemon threads with a bounded queue; a full queue rejects. */
    static ExecutorService bounded(String name, int threads, int queue) {
        AtomicInteger n = new AtomicInteger();
        return new ThreadPoolExecutor(threads, threads, 0L, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(queue), r -> {
            Thread t = new Thread(r, threads == 1 ? name : name + "-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        }, new ThreadPoolExecutor.AbortPolicy());
    }

    /** Run {@code task} on {@code pool}; a full (or shut) pool answers "unreachable" at once instead of throwing. */
    static CompletableFuture<Reply> submit(ExecutorService pool, Supplier<Reply> task) {
        try {
            return CompletableFuture.supplyAsync(task, pool);
        } catch (RejectedExecutionException e) {
            return CompletableFuture.completedFuture(new Reply(0, null));
        }
    }

    public MarketLedger ledger() {
        return ledger;
    }

    /** A read (browse, listing, box, heartbeat, report): no counter, no ordering. */
    public CompletableFuture<Reply> read(String sub, JsonObject body) {
        return submit(reads, () -> send(sub, body));
    }

    /** {@link #read} on behalf of {@code player}: refused at once (unreachable) past {@link #PER_PLAYER} of theirs. */
    public CompletableFuture<Reply> read(String sub, JsonObject body, UUID player) {
        return perPlayer.run(player, () -> read(sub, body), () -> new Reply(0, null));
    }

    /** {@link #mutate} on behalf of {@code player}: refused at once (unreachable) past {@link #PER_PLAYER} of theirs. */
    public CompletableFuture<Reply> mutate(String sub, JsonObject body, UUID player) {
        return perPlayer.run(player, () -> mutate(sub, body), () -> new Reply(0, null));
    }

    /** A mutation: ordered, counted, and closes the ledger if the relay says this world is a backup. */
    public CompletableFuture<Reply> mutate(String sub, JsonObject body) {
        return submit(mutations, () -> {
            long counter = ledger.next();
            // Only a ledger that is really closed refuses for good (and refunds). A counter that couldn't be
            // written (a disk error, or the market stopping under a queued send) is "no answer": the escrow is
            // kept and sent again later, never refunded while an earlier send may have reached the relay.
            if (counter < 0) return ledger.isClosed() ? new Reply(200, error("world_closed")) : new Reply(0, null);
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
        });
    }

    public void shutdown() {
        mutations.shutdown();
        reads.shutdown();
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
            Reply r = new Reply(res.statusCode(), parse(res.body()));
            if (r.notProven()) forgetRefusedProof(body);
            return r;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Reply(0, null);
        } catch (Exception e) {
            LOGGER.debug("[DungeonTrain] Market {} failed: {}", sub, e.toString());
            return new Reply(0, null);
        }
    }

    /**
     * The relay refused the proof {@code body} carried (it forgot it: a restart, or its window ran out):
     * drop it from the cache, so every market path, the trader window, escrow retries, deliveries and the
     * heartbeat alike, proves again on its next try instead of resending a dead proof for minutes.
     */
    private void forgetRefusedProof(JsonObject body) {
        UUID uuid = uuidOf(body.has("uuid") ? body.get("uuid").getAsString() : null);
        String serverId = body.has("serverId") ? body.get("serverId").getAsString() : null;
        if (uuid == null || serverId == null) return;
        LOGGER.info("[DungeonTrain] Market: the relay no longer accepts this sign-in proof; proving again");
        games.brennan.dungeontrain.builder.relay.RelayOwnerProof.forgetRefused(baseUrl.get(), uuid, serverId);
    }

    /** A uuid as the market bodies carry it (32 hex, no dashes), or null. */
    static UUID uuidOf(String uuid32) {
        if (uuid32 == null || !uuid32.matches("[0-9a-fA-F]{32}")) return null;
        return new UUID(Long.parseUnsignedLong(uuid32.substring(0, 16), 16),
            Long.parseUnsignedLong(uuid32.substring(16), 16));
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

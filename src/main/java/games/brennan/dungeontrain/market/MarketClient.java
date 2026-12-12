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
import java.util.function.Function;
import java.util.function.LongSupplier;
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
 *
 * <p>A call that dies on a dead connection is sent once more on a fresh one (see {@link #isDeadSocket}).
 * The relay drops an idle keep-alive socket after a few seconds; the JDK keeps it far longer and never
 * resends a POST on its own, so without this the first call after a short pause often failed at once
 * ("header parser received no bytes") and the trader window said the market wasn't answering.</p>
 *
 * <p>Better still, the dead connection is not used at all: after {@link #IDLE_REFRESH_MS} with no call
 * the shared client is replaced before the next send, so a pooled socket is only reused while the relay
 * still holds it open. A short blip gets one more try after {@link #BLIP_RETRY_MS}.</p>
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

    /** Under the relay's 5 s keep-alive (Apache {@code KeepAliveTimeout 5}), with room for latency. */
    static final long IDLE_REFRESH_MS = 4_000;
    /** Wait before the last try on a dead connection: long enough for a short network blip to pass. */
    static final long BLIP_RETRY_MS = 1_500;

    private static HttpClient newClient() {
        return HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(8))
            .build();
    }

    /** One send: the answer, and what went wrong on the way if it never got one (else null). */
    private record Attempt(Reply reply, Throwable error) {
    }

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
    private final LongSupplier clockMs;
    /** Delays before each retry on a dead connection: the first at once, the last after a blip. */
    private final long[] retryDelaysMs;

    private final Object httpLock = new Object();
    private HttpClient http = newClient();
    private long lastActivityMs;
    private int inFlight;

    public MarketClient(Supplier<String> baseUrl, MarketLedger ledger) {
        this(baseUrl, ledger, () -> System.nanoTime() / 1_000_000L, new long[] {0, BLIP_RETRY_MS});
    }

    /** With the clock and retry delays given (tests jump the clock and pass no delays). */
    MarketClient(Supplier<String> baseUrl, MarketLedger ledger, LongSupplier clockMs, long[] retryDelaysMs) {
        this.baseUrl = baseUrl;
        this.ledger = ledger;
        this.clockMs = clockMs;
        this.retryDelaysMs = retryDelaysMs.clone();
        this.lastActivityMs = clockMs.getAsLong();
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
        return submit(reads, () -> withRetries(sub, true, c -> send(c, sub, body)).reply());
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
            // Retried only with an idempotency key: the relay answers a repeated key before it acts, so a
            // first send that did land is not done twice. Each try takes a new counter, as every retry must.
            Reply r = withRetries(sub, body.has("idem"), c -> sendCounted(c, sub, body)).reply();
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
        synchronized (httpLock) {
            http.shutdown();
        }
    }

    /**
     * Send on the shared client; if the connection died under it and {@code mayRetry}, try again on a fresh
     * client after each of {@link #retryDelaysMs}. Timeouts and relay answers are final.
     */
    private Attempt withRetries(String sub, boolean mayRetry, Function<HttpClient, Attempt> attempt) {
        HttpClient shared = acquire();
        Attempt a;
        try {
            a = attempt.apply(shared);
        } finally {
            release();
        }
        for (int i = 0; mayRetry && i < retryDelaysMs.length && isDeadSocket(a.error()); i++) {
            if (retryDelaysMs[i] > 0 && !pause(retryDelaysMs[i])) return a;
            LOGGER.debug("[DungeonTrain] Market {} dead connection, retrying on a fresh one ({})", sub, i + 1);
            a = onFreshClient(attempt);
        }
        return a;
    }

    /** Sleep {@code ms}; false if interrupted (the market is stopping). */
    private static boolean pause(long ms) {
        try {
            Thread.sleep(ms);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * The shared client for one call. If nothing has run for {@link #IDLE_REFRESH_MS}, the relay may already
     * have closed every pooled socket, so start a new client instead of reusing one that is dead. The old
     * client is shut down gracefully, outside the lock; nothing is in flight on it.
     */
    private HttpClient acquire() {
        HttpClient old = null;
        HttpClient use;
        synchronized (httpLock) {
            long idle = clockMs.getAsLong() - lastActivityMs;
            if (inFlight == 0 && idle >= IDLE_REFRESH_MS) {
                old = http;
                http = newClient();
                LOGGER.debug("[DungeonTrain] Market connection idle {} ms, opening a fresh one", idle);
            }
            inFlight++;
            use = http;
        }
        if (old != null) old.shutdown();
        return use;
    }

    private void release() {
        synchronized (httpLock) {
            inFlight--;
            lastActivityMs = clockMs.getAsLong();
        }
    }

    /** {@code body} with this world's id and a fresh counter, sent on {@code client}. */
    private Attempt sendCounted(HttpClient client, String sub, JsonObject body) {
        long counter = ledger.next();
        // Only a ledger that is really closed refuses for good (and refunds). A counter that couldn't be
        // written (a disk error, or the market stopping under a queued send) is "no answer": the escrow is
        // kept and sent again later, never refunded while an earlier send may have reached the relay.
        if (counter < 0) {
            return new Attempt(ledger.isClosed() ? new Reply(200, error("world_closed")) : new Reply(0, null), null);
        }
        JsonObject b = body.deepCopy();
        JsonObject world = new JsonObject();
        world.addProperty("id", ledger.worldId());
        world.addProperty("counter", counter);
        b.add("world", world);
        return send(client, sub, b);
    }

    /** Run {@code attempt} on a client of its own, so it cannot pick up another stale pooled socket. */
    private static Attempt onFreshClient(Function<HttpClient, Attempt> attempt) {
        HttpClient fresh = newClient();
        try {
            return attempt.apply(fresh);
        } finally {
            fresh.shutdown();
        }
    }

    /**
     * Whether {@code t} is a connection that died under the call (a pooled socket the relay had already
     * closed, a reset): worth one more try straight away. Not a timeout: the relay may still be working on
     * it, and a second 12 s wait would hold a market thread twice as long.
     */
    static boolean isDeadSocket(Throwable t) {
        while ((t instanceof java.util.concurrent.CompletionException || t instanceof java.util.concurrent.ExecutionException)
                && t.getCause() != null) {
            t = t.getCause();
        }
        return t instanceof java.io.IOException && !(t instanceof java.net.http.HttpTimeoutException);
    }

    private Attempt send(HttpClient client, String sub, JsonObject body) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl.get() + sub))
                .timeout(TIMEOUT)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();
            HttpResponse<String> res = client.send(req, HttpResponse.BodyHandlers.ofString());
            Reply r = new Reply(res.statusCode(), parse(res.body()));
            if (r.notProven()) forgetRefusedProof(body);
            return new Attempt(r, null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Attempt(new Reply(0, null), null);
        } catch (Exception e) {
            LOGGER.debug("[DungeonTrain] Market {} failed: {}", sub, e.toString());
            return new Attempt(new Reply(0, null), e);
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

package games.brennan.dungeontrain.net.relay;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * A shared {@link HttpClient} to the relay that never hands out a connection the relay has already closed.
 *
 * <p>The relay drops an idle keep-alive socket after 5 s (Apache {@code KeepAliveTimeout 5}); the JDK keeps
 * it far longer and never resends a POST on its own, so on a player's network (where the relay's close is
 * often lost on the way) the next call failed at once with "HTTP/1.1 header parser received no bytes".
 * Two defences:</p>
 * <ul>
 *   <li>After {@link #IDLE_REFRESH_MS} with nothing in flight, the shared client is replaced before the
 *       next send, so a pooled socket is only reused while the relay still holds it open.</li>
 *   <li>A call that dies on a dead connection (see {@link #isDeadSocket}) is sent again on a fresh client
 *       of its own, at once and then after {@link #BLIP_RETRY_MS} — but only a call the caller says is safe
 *       to repeat. The JDK pool reuses its oldest idle socket first, so a busy client can still hand out a
 *       dead one; only the retry (or {@link #sendOnceFresh}) covers that.</li>
 * </ul>
 *
 * <p>Not {@code jdk.httpclient.keepalive.timeout}: the JDK reads it once per JVM, when the first HttpClient
 * anywhere is built, and it would change every client.</p>
 */
public final class RelayConnection {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Under the relay's 5 s keep-alive (Apache {@code KeepAliveTimeout 5}), with room for latency. */
    public static final long IDLE_REFRESH_MS = 4_000;
    /** Wait before the last try on a dead connection: long enough for a short network blip to pass. */
    public static final long BLIP_RETRY_MS = 1_500;

    private final String label;
    private final Supplier<HttpClient> factory;
    private final LongSupplier clockMs;
    private final long[] retryDelaysMs;

    private final Object lock = new Object();
    private HttpClient http;
    private long lastActivityMs;
    private int inFlight;

    /** A connection over HTTP/1.1 (pinned for local http:// relays) that gives up connecting after {@code connectTimeout}. */
    public RelayConnection(String label, Duration connectTimeout) {
        this(label, () -> HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(connectTimeout).build());
    }

    /** A connection on the real clock, retrying a dead socket at once and then after a blip. */
    public RelayConnection(String label, Supplier<HttpClient> factory) {
        this(label, factory, () -> System.nanoTime() / 1_000_000L, new long[] {0, BLIP_RETRY_MS});
    }

    /** With the clock and retry delays given (tests jump the clock and pass no delays). */
    public RelayConnection(String label, Supplier<HttpClient> factory, LongSupplier clockMs, long[] retryDelaysMs) {
        this.label = label;
        this.factory = factory;
        this.clockMs = clockMs;
        this.retryDelaysMs = retryDelaysMs.clone();
        this.http = factory.get();
        this.lastActivityMs = clockMs.getAsLong();
    }

    /** Delays before each retry on a dead connection (a copy). */
    public long[] retryDelaysMs() {
        return retryDelaysMs.clone();
    }

    /** A new client of its own, for one call; the caller shuts it down. */
    public HttpClient fresh() {
        return factory.get();
    }

    /**
     * The shared client for one call; pair with {@link #release()}. If nothing has run for
     * {@link #IDLE_REFRESH_MS}, the relay may already have closed every pooled socket, so a new client is
     * started instead. The old one is shut down gracefully, outside the lock; nothing is in flight on it.
     */
    public HttpClient acquire() {
        HttpClient old = null;
        HttpClient use;
        synchronized (lock) {
            long idle = clockMs.getAsLong() - lastActivityMs;
            if (inFlight == 0 && idle >= IDLE_REFRESH_MS) {
                old = http;
                http = factory.get();
                LOGGER.debug("[DungeonTrain] {} connection idle {} ms, opening a fresh one", label, idle);
            }
            inFlight++;
            use = http;
        }
        if (old != null) old.shutdown();
        return use;
    }

    /** One call on the {@link #acquire()}d client is done. */
    public void release() {
        synchronized (lock) {
            inFlight--;
            lastActivityMs = clockMs.getAsLong();
        }
    }

    public void shutdown() {
        synchronized (lock) {
            http.shutdown();
        }
    }

    /**
     * Send {@code req} on the shared client. If its connection dies under it and {@code mayRetry}, send it
     * again on a fresh client after each of the retry delays. A timeout or any relay answer is final. The
     * future fails with the last error (unwrapped) when no try got an answer.
     */
    public CompletableFuture<HttpResponse<String>> sendAsync(HttpRequest req, boolean mayRetry) {
        HttpClient client = acquire();
        CompletableFuture<HttpResponse<String>> first;
        try {
            first = client.sendAsync(req, HttpResponse.BodyHandlers.ofString());
        } catch (Throwable t) {
            release();
            return CompletableFuture.failedFuture(t);
        }
        first = first.whenComplete((r, t) -> release());
        return mayRetry ? retryOnDeadSocket(first, req, 0) : unwrapped(first);
    }

    /**
     * Send {@code req} once, on a client of its own, so it cannot pick up a pooled socket the relay already
     * closed. For calls that must never be sent twice.
     */
    public CompletableFuture<HttpResponse<String>> sendOnceFresh(HttpRequest req) {
        return unwrapped(onFreshClient(req));
    }

    private CompletableFuture<HttpResponse<String>> retryOnDeadSocket(CompletableFuture<HttpResponse<String>> attempt,
                                                                     HttpRequest req, int i) {
        return attempt.handle((r, t) -> {
            if (t == null) return CompletableFuture.completedFuture(r);
            Throwable cause = unwrap(t);
            if (i >= retryDelaysMs.length || !isDeadSocket(cause)) return CompletableFuture.<HttpResponse<String>>failedFuture(cause);
            LOGGER.debug("[DungeonTrain] {} {} dead connection, retrying on a fresh one ({}): {}",
                label, req.uri().getPath(), i + 1, cause.toString());
            CompletableFuture<Void> wait = retryDelaysMs[i] > 0
                ? CompletableFuture.runAsync(() -> { }, CompletableFuture.delayedExecutor(retryDelaysMs[i], TimeUnit.MILLISECONDS))
                : CompletableFuture.completedFuture(null);
            return retryOnDeadSocket(wait.thenCompose(v -> onFreshClient(req)), req, i + 1);
        }).thenCompose(f -> f);
    }

    private CompletableFuture<HttpResponse<String>> onFreshClient(HttpRequest req) {
        HttpClient fresh = factory.get();
        try {
            return fresh.sendAsync(req, HttpResponse.BodyHandlers.ofString()).whenComplete((r, t) -> fresh.shutdown());
        } catch (Throwable t) {
            fresh.shutdown();
            return CompletableFuture.failedFuture(t);
        }
    }

    private static <T> CompletableFuture<T> unwrapped(CompletableFuture<T> f) {
        return f.handle((r, t) -> t == null ? CompletableFuture.completedFuture(r) : CompletableFuture.<T>failedFuture(unwrap(t)))
            .thenCompose(x -> x);
    }

    static Throwable unwrap(Throwable t) {
        while ((t instanceof CompletionException || t instanceof ExecutionException) && t.getCause() != null) {
            t = t.getCause();
        }
        return t;
    }

    /**
     * Whether {@code t} is a connection that died under the call (a pooled socket the relay had already
     * closed, a reset): worth one more try straight away. Not a timeout: the relay may still be working on
     * it, and a second wait would hold the caller twice as long.
     */
    public static boolean isDeadSocket(Throwable t) {
        if (t == null) return false;
        t = unwrap(t);
        return t instanceof java.io.IOException && !(t instanceof java.net.http.HttpTimeoutException);
    }
}

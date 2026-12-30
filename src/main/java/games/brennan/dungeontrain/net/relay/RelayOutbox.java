package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeonbackup.api.Located;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntConsumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Durable, server-side outbox for the relay <em>telemetry</em> POSTs (run-summary, death-equipment,
 * world-info, book-read, shared-book, echo-used), so a record survives a relay outage / offline
 * launch and is delivered on the next flush instead of being silently dropped. The telemetry
 * reporters were fire-and-forget ({@code sendAsync(...).exceptionally(log & drop)}); this is the
 * store that turns them into at-least-once delivery.
 *
 * <p>The direct client-side analogue is
 * {@link games.brennan.dungeontrain.client.chat.ChatOutbox} (title-screen menu chat). This class is
 * its server-side, endpoint-generic sibling: one file for all telemetry endpoints, keyed by a
 * relay <b>path</b> (not a full URL) so a queued item always targets the <i>current</i> build's relay
 * — {@link DungeonTrain#relayBaseUrl()} is resolved at flush time (dev vs live differ by branch).</p>
 *
 * <p>Backed by {@code dungeontrain-relay-outbox.json} in the MC config dir
 * ({@code {"pending":[{key, path, body, createdAtMs}]}}), written through atomically (tmp + rename).
 * Best-effort: a missing or corrupt file yields an empty queue and never throws into the game thread.</p>
 *
 * <p><b>Delivery is at-least-once</b>: an item is removed <i>only after</i> the relay confirms a 2xx,
 * so a record is never silently lost; the cost is a rare duplicate if the process dies after the relay
 * accepts the POST but before this persists the removal (each item carries a unique {@code key} the
 * relay could use to collapse that case). A non-retryable {@code 4xx} (a rejected/poison payload) is
 * dropped rather than retried forever; {@code 408 / 429 / 5xx} and network failures are kept for the
 * next flush. The queue is bounded by count (oldest evicted) and by age, so a permanently-offline
 * client can neither grow the file without limit nor replay weeks-stale telemetry.</p>
 */
public final class RelayOutbox {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Bounded so a permanently-offline client can't grow the file without limit (oldest evicted). */
    static final int MAX_ITEMS = 500;
    /** Stale telemetry past this age is evicted rather than replayed on a much-later reconnect. */
    static final long MAX_AGE_MS = Duration.ofDays(14).toMillis();
    /** Pre-relocation name, sitting loose in {@code config/}. Kept for the read fallback. */
    private static final String FILE_NAME = "dungeontrain-relay-outbox.json";

    /** Name inside {@code <gameDir>/dungeontrain/outbox/}. */
    private static final String NEW_FILE_NAME = "relay-outbox.json";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(8);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    /**
     * Telemetry paths coalesced into a single {@code POST /telemetry/batch} on each flush instead of one
     * POST per event — {@code /telemetry/book-read} alone peaked at 1456 hits/5min. These are the pure,
     * idempotent record ingests the relay's batch endpoint accepts. Moderated / stateful paths
     * ({@code /books/submit}, {@code /narratives/submit}, {@code /deathnotes/*}, {@code /reincarnations/used})
     * are intentionally absent — they keep their own one-per-item delivery.
     */
    private static final Set<String> BATCHABLE_PATHS = Set.of(
            "/telemetry/book-read", "/telemetry/run-summary", "/telemetry/death",
            "/telemetry/world-info", "/telemetry/death-equipment", "/telemetry/death-detail",
            "/telemetry/death-inventory", "/telemetry/builder-time", "/telemetry/portal-stats", "/telemetry/perf-help");
    /** Paths whose POST carries the player's proof when there is one ({@link RequestProof}), added as it is sent. */
    static final Set<String> PROOF_PATHS = Set.of(
            "/hacks/report", "/hacks/detect", "/hacks/outcomes/ack", "/chest/change", "/telemetry/run-summary",
            InventoryRestoreClient.ACK_PATH, NapRestoreClient.ACK_PATH, RoomRestoreClient.ACK_PATH);
    /**
     * The proof paths the relay also takes a server voucher on ({@link PlayerVouchers}): what a server
     * sends about a player who joined it. Everything else of a player's needs their own proof.
     */
    static final Set<String> VOUCHER_PATHS = Set.of(
            "/hacks/report", "/hacks/detect", "/hacks/outcomes/ack", "/chest/change", "/telemetry/run-summary");
    /** Paths whose 403 means "send it with a proof": held for a later try, not dropped. */
    static final Set<String> HELD_ON_403_PATHS = Set.of(InventoryRestoreClient.ACK_PATH, NapRestoreClient.ACK_PATH,
            RoomRestoreClient.ACK_PATH);
    private static final String BATCH_PATH = "/telemetry/batch";
    /** Batch-POST statuses that mean "this relay can't take the batch" → deliver the items individually. */
    private static final Set<Integer> BATCH_FALLBACK_STATUSES = Set.of(404, 405, 413, 501);

    /**
     * Delivery transport seam. Resolves to the HTTP status code, or a negative value on a network-level
     * failure (connection refused, unknown host, timeout) — both are handled by {@link #onResult}.
     * Injectable so the queue logic can be unit-tested without a network or the game.
     */
    @FunctionalInterface
    interface Sender {
        CompletableFuture<Integer> send(String url, String body);
    }

    /**
     * Batch transport seam — like {@link Sender} but exposes the response body, since {@code
     * /telemetry/batch} answers with per-item {@code {key,status}} results the outbox must read to remove
     * only the confirmed items. {@code status} is the HTTP status of the batch POST itself (negative on a
     * network failure); {@code body} is the response text (null when there is none).
     */
    @FunctionalInterface
    interface BatchSender {
        CompletableFuture<RelayResponse> send(String url, String ndjson);
    }

    /**
     * JSON transport that exposes the RESPONSE, used for the one-off paths a {@link ResponseHandler} is
     * watching ({@code /books/submit} — the relay answers a duplicate upload with a suspension verdict
     * the game has to tell the player about). Identical to {@link Sender} on the wire; it just keeps the
     * body instead of throwing it away, so only handler-watched paths pay for reading it.
     */
    @FunctionalInterface
    interface BodySender {
        CompletableFuture<RelayResponse> send(String url, String body);
    }

    /**
     * Callback for a delivered one-off POST on a watched path: the REQUEST body is passed back alongside
     * the response so a handler can recover who the item was about (the relay's answer need not repeat
     * it). Invoked on the HTTP client's thread — a handler that touches game state must hop to the
     * server thread itself. Never invoked for batched telemetry, and never allowed to throw into the
     * queue (see {@link #sendOne}).
     */
    @FunctionalInterface
    public interface ResponseHandler {
        void onResponse(String requestBody, int status, String responseBody);
    }

    /** HTTP status + body of one relay POST (negative status on a network-level failure). */
    record RelayResponse(int status, String body) {}

    private static final RelayOutbox INSTANCE = new RelayOutbox(
            RelayOutbox::defaultFile, defaultSender(), defaultBatchSender(), defaultBodySender(),
            DungeonTrain::relayBaseUrl, System::currentTimeMillis);

    public static RelayOutbox get() {
        return INSTANCE;
    }

    private final LinkedHashMap<String, Item> pending = new LinkedHashMap<>(); // key -> item (oldest first)
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();        // keys with a send in progress; changed only under the lock
    private final Supplier<Path> fileSupplier;
    private final Sender sender;
    private final BatchSender batchSender;
    private final BodySender bodySender;
    /** path -> handler for one-off POSTs whose response the game acts on. Empty for every other path. */
    private final Map<String, ResponseHandler> responseHandlers = new ConcurrentHashMap<>();
    private final Supplier<String> baseUrl;
    private final LongSupplier nowMs;
    private Path file;
    private boolean loaded;
    private int batchDepth; // >0 while inside runBatched(): suppresses the per-enqueue flush so a burst coalesces
    /**
     * path -> most items of that path the queue holds. A capped path evicts its own oldest first, so a
     * burst on it (player-driven) can never push other telemetry out of the shared {@link #MAX_ITEMS}.
     */
    private final Map<String, Integer> pathCaps = new ConcurrentHashMap<>();

    /** {@code owner} is the player the item came from (null for server-made records). */
    private record Item(String key, String path, String body, long createdAtMs, String owner) {}

    /** Last time an over-cap eviction was logged; one WARN a minute is enough to show it happened. */
    private long lastEvictLogMs;
    private int evictedSinceLog;

    /** Package-private for tests — inject the file location, single transport, relay base, and clock. */
    RelayOutbox(Supplier<Path> fileSupplier, Sender sender, Supplier<String> baseUrl, LongSupplier nowMs) {
        this(fileSupplier, sender, defaultBatchSender(), baseUrl, nowMs);
    }

    /** Package-private for tests — additionally inject the batch transport. */
    RelayOutbox(Supplier<Path> fileSupplier, Sender sender, BatchSender batchSender,
                Supplier<String> baseUrl, LongSupplier nowMs) {
        this(fileSupplier, sender, batchSender, defaultBodySender(), baseUrl, nowMs);
    }

    /** Package-private for tests — additionally inject the response-exposing transport. */
    RelayOutbox(Supplier<Path> fileSupplier, Sender sender, BatchSender batchSender, BodySender bodySender,
                Supplier<String> baseUrl, LongSupplier nowMs) {
        this.fileSupplier = fileSupplier;
        this.sender = sender;
        this.batchSender = batchSender;
        this.bodySender = bodySender;
        this.baseUrl = baseUrl;
        this.nowMs = nowMs;
    }

    /**
     * Watch {@code path}: every future delivery on it reports its response to {@code handler} (last
     * registration wins). Registered once at mod init; a path with no handler keeps the cheaper
     * status-only transport and behaves exactly as before.
     */
    public void onResponse(String path, ResponseHandler handler) {
        if (path == null || path.isBlank() || handler == null) return;
        responseHandlers.put(path, handler);
    }

    /** Hold at most {@code max} queued items of {@code path} (oldest of that path evicted first). Idempotent. */
    public void capPath(String path, int max) {
        if (path == null || path.isBlank() || max < 1) return;
        pathCaps.put(path, max);
    }

    /** Queued items of {@code path}. Tests and diagnostics. */
    public synchronized int pendingCount(String path) {
        ensureLoaded();
        return pendingCount0(path);
    }

    /**
     * Queue a telemetry {@code body} for relay {@code path} (e.g. {@code /telemetry/run-summary}) and
     * immediately try to deliver it. Called on the server thread; never throws. Online → the flush
     * delivers and removes it right away; offline → it stays queued for the next {@link #flush()}.
     * Callers keep their own consent gate — nothing reaches here the player hasn't consented to.
     */
    public void enqueue(String path, String body) {
        enqueue(path, body, null);
    }

    /**
     * As {@link #enqueue(String, String)}, tagged with the player it came from. When the queue is over
     * {@link #MAX_ITEMS} the fullest kind loses first, and within it the player holding the most, so one
     * player or one kind can only ever push out its own items.
     */
    public void enqueue(String path, String body, UUID owner) {
        if (path == null || path.isBlank() || body == null || body.isBlank()) {
            return;
        }
        if (games.brennan.dungeontrain.cheat.OffRecordWorld.isApart()) {
            // Test mode and Server Test are off the record: nothing it does is queued, so nothing can flush later
            // from a live world either.
            return;
        }
        boolean flushNow;
        synchronized (this) {
            ensureLoaded();
            String key = UUID.randomUUID().toString(); // dedup handle + relay idempotency key
            pending.put(key, new Item(key, path, body, nowMs.getAsLong(), owner == null ? null : owner.toString()));
            evictPath(path);
            evict();
            save();
            flushNow = (batchDepth == 0); // inside a runBatched() scope → defer to its single trailing flush
        }
        if (flushNow) {
            flush();
        }
    }

    /**
     * Run {@code work} as a single batch window: any {@link #enqueue} it makes are persisted but their
     * immediate per-item flush is suppressed, then exactly ONE {@link #flush()} runs when the outermost
     * scope exits — so a burst of enqueues (e.g. the ~5 per-death telemetry reporters fired together in
     * {@code RunStatsEvents.onPlayerDeath}) coalesces into a single {@code POST /telemetry/batch} instead
     * of one request each. Without this, each {@code enqueue} flushes immediately and reserves its item
     * in-flight before the async POST returns, so a synchronous burst still fans out one request per item.
     *
     * <p>Server-thread only, matching {@link #enqueue}; reentrant (nested scopes flush once, at the
     * outermost exit). {@code work} always runs; a throw still triggers the trailing flush so nothing
     * queued in the window is stranded.</p>
     */
    public void runBatched(Runnable work) {
        synchronized (this) {
            batchDepth++;
        }
        try {
            work.run();
        } finally {
            boolean flushNow;
            synchronized (this) {
                batchDepth--;
                flushNow = (batchDepth == 0);
            }
            if (flushNow) {
                flush();
            }
        }
    }

    /**
     * Attempt to deliver every queued record, removing each only after the relay confirms a 2xx.
     * Unreachable relay / network failure → items stay queued. Safe to call repeatedly (on submit, on
     * the periodic tick, on server start) and from any thread: a key is sent only while it is queued and no
     * other flush holds it ({@link #reserve}).
     */
    public void flush() {
        List<Item> snapshot;
        synchronized (this) {
            ensureLoaded();
            if (evict()) {
                save();
            }
            if (pending.isEmpty()) {
                return;
            }
            snapshot = new ArrayList<>(pending.values());
        }
        String base = baseUrl.get();
        if (base == null || base.isBlank()) {
            return; // no destination resolved → hold everything for a later flush
        }
        // Coalesce the batchable telemetry into ONE /telemetry/batch POST; everything else (moderated /
        // stateful paths) keeps its own one-per-item delivery.
        List<Item> batch = new ArrayList<>();
        for (Item it : snapshot) {
            if (BATCHABLE_PATHS.contains(it.path())) {
                batch.add(it);
            } else {
                sendOne(base, it);
            }
        }
        if (!batch.isEmpty()) {
            sendBatch(base, batch);
        }
    }

    /** Deliver one item on the single transport (moderated/stateful paths, and the batch fallback). */
    private void sendOne(String base, Item it) {
        if (!reserve(it)) {
            return; // another flush is delivering this one, or already has
        }
        if (!PROOF_PATHS.contains(it.path())) {
            dispatch(base, it, it.body(), status -> { });
            return;
        }
        // The proof goes on a copy made here: the stored item, its file and the handlers never hold it.
        UUID player = RequestProof.uuidOf(it.body());
        proofFor(it, player, base).thenAccept(proof ->
            dispatch(base, it, RequestProof.addTo(it.body(), proof), status -> {
                if (status == 403) RequestProof.refused(player, base, proof);
            }));
    }

    /** The proof to send with {@code it}: the player's own, or on a voucher path the voucher they handed this server. */
    private static CompletableFuture<SharedCarriageClient.OwnerProof> proofFor(Item it, UUID player, String base) {
        return VOUCHER_PATHS.contains(it.path())
                ? RequestProof.obtainOrVoucher(player, base)
                : RequestProof.obtain(player, base);
    }

    /** POST {@code body} for {@code it}, whose key is already reserved; {@code onStatus} hears the relay's answer. */
    private void dispatch(String base, Item it, String body, IntConsumer onStatus) {
        String url = base + it.path();
        ResponseHandler handler = responseHandlers.get(it.path());
        try {
            if (handler != null) {
                bodySender.send(url, body).whenComplete((resp, t) -> {
                    if (t != null || resp == null) {
                        release(it); // transport failed unexpectedly → keep for the next flush
                        return;
                    }
                    // The handler runs BEFORE the queue verdict so the game reacts even to a 4xx the
                    // queue is about to drop — that rejection is the whole point of watching the path.
                    try {
                        handler.onResponse(it.body(), resp.status(), resp.body());
                    } catch (Throwable ht) {
                        LOGGER.debug("[DungeonTrain] relay outbox response handler for {} threw: {}",
                                it.path(), ht.toString());
                    }
                    finish(it, resp.status(), onStatus);
                });
                return;
            }
            sender.send(url, body).whenComplete((status, t) -> {
                if (t == null && status != null) {
                    finish(it, status, onStatus);
                } else {
                    release(it); // send future failed unexpectedly → keep for the next flush
                }
            });
        } catch (Throwable t) {
            release(it);
            LOGGER.debug("[DungeonTrain] relay outbox send threw for {}: {}", it.path(), t.toString());
        }
    }

    /** Tell {@code onStatus} the relay's answer, then settle the item whatever that does. */
    private void finish(Item it, int status, IntConsumer onStatus) {
        try {
            onStatus.accept(status);
        } finally {
            settle(it, status);
        }
    }

    /**
     * Claim {@code it} for sending; false when another flush holds it or has already delivered it. A
     * flush sends from a copy of the queue, so the item may have left {@link #pending} since the copy.
     */
    private synchronized boolean reserve(Item it) {
        return pending.containsKey(it.key()) && inFlight.add(it.key());
    }

    /** Give up the claim on {@code it} without an answer: still queued, so the next flush sends it again. */
    private synchronized void release(Item it) {
        inFlight.remove(it.key());
    }

    /**
     * Apply the relay's answer and give up the claim in one step under the lock, so no flush can find the
     * item still queued but unclaimed after it was delivered.
     */
    private synchronized void settle(Item it, int status) {
        try {
            onResult(it, status);
        } finally {
            inFlight.remove(it.key());
        }
    }

    /**
     * Deliver the batchable items as a single NDJSON {@code POST /telemetry/batch}. Reserves in-flight for
     * each key (skipping any a prior flush still holds), and on completion applies the relay's per-item
     * {@code {key,status}} verdicts through {@link #onResult}. A batch-level failure keeps every item for
     * the next flush; a relay that predates the endpoint (404/405/413/501) transparently falls back to
     * individual delivery, so an old relay is never wedged.
     */
    private void sendBatch(String base, List<Item> batch) {
        List<Item> toSend = new ArrayList<>();
        for (Item it : batch) {
            if (reserve(it)) {
                toSend.add(it);
            }
        }
        if (toSend.isEmpty()) {
            return;
        }
        // Proofs go on copies of the bodies made here, as in sendOne: the stored items never hold one.
        Map<String, String> proven = new ConcurrentHashMap<>();
        List<CompletableFuture<Void>> waits = new ArrayList<>();
        for (Item it : toSend) {
            if (!PROOF_PATHS.contains(it.path())) continue;
            waits.add(proofFor(it, RequestProof.uuidOf(it.body()), base)
                    .thenAccept(proof -> {
                        if (proof != null) proven.put(it.key(), RequestProof.addTo(it.body(), proof));
                    })
                    .exceptionally(t -> null));
        }
        CompletableFuture.allOf(waits.toArray(CompletableFuture[]::new))
                .whenComplete((v, t) -> postBatch(base, toSend, proven));
    }

    /** POST the reserved {@code toSend} as one batch; {@code proven} holds the bodies that carry a proof, by key. */
    private void postBatch(String base, List<Item> toSend, Map<String, String> proven) {
        String url = base + BATCH_PATH;
        try {
            String ndjson = buildNdjson(toSend, proven);
            batchSender.send(url, ndjson).whenComplete((res, t) -> {
                if (t != null || res == null) {
                    toSend.forEach(this::release); // transport failed unexpectedly → keep all for the next flush
                    return;
                }
                handleRelayResponse(base, toSend, res);
            });
        } catch (Throwable t) {
            toSend.forEach(this::release);
            LOGGER.debug("[DungeonTrain] relay outbox batch send threw: {}", t.toString());
        }
    }

    /**
     * Apply a completed batch POST: per-item verdicts on 2xx, individual fallback on 404/405/413/501, else
     * hold. The items arrive still claimed; every branch ends each claim.
     */
    private void handleRelayResponse(String base, List<Item> sent, RelayResponse res) {
        int status = res.status();
        if (status >= 200 && status < 300 && res.body() != null) {
            Map<String, Integer> byKey = parseRelayResponses(res.body());
            for (Item it : sent) {
                Integer st = byKey.get(it.key());
                if (st != null) {
                    settle(it, st); // reported → remove on 2xx, drop on poison, keep on transient
                } else {
                    release(it); // an unreported key stays queued (defensive) and retries on the next flush
                }
            }
            return;
        }
        if (BATCH_FALLBACK_STATUSES.contains(status)) {
            LOGGER.debug("[DungeonTrain] relay outbox: /telemetry/batch -> HTTP {}; delivering {} item(s) individually.",
                    status, sent.size());
            for (Item it : sent) {
                release(it); // sendOne claims it again
                sendOne(base, it);
            }
            return;
        }
        // network failure / 5xx / 429 / other → keep everything for the next flush
        sent.forEach(this::release);
        LOGGER.debug("[DungeonTrain] relay outbox: /telemetry/batch held {} item(s) -> HTTP {} (will retry).",
                sent.size(), status);
    }

    /** Build the NDJSON batch body — one {@code {path,key,body}} object per item (body inlined as JSON). */
    // An item whose key is in {@code bodies} is sent with that body (it carries a proof) in place of its stored one.
    static String buildNdjson(List<Item> items, Map<String, String> bodies) {
        StringBuilder sb = new StringBuilder();
        for (Item it : items) {
            JsonObject line = new JsonObject();
            line.addProperty("path", it.path());
            line.addProperty("key", it.key());
            String body = bodies.getOrDefault(it.key(), it.body());
            try {
                line.add("body", JsonParser.parseString(body));
            } catch (Exception e) {
                line.addProperty("body", it.body()); // non-JSON body (shouldn't happen) → send as-is; relay 400s it
            }
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(line);
        }
        return sb.toString();
    }

    /** Parse {@code {results:[{key,status}]}} into a key→status map. Malformed → empty (all kept for retry). */
    private static Map<String, Integer> parseRelayResponses(String body) {
        Map<String, Integer> out = new HashMap<>();
        try {
            JsonElement arr = JsonParser.parseString(body).getAsJsonObject().get("results");
            if (arr != null && arr.isJsonArray()) {
                for (JsonElement el : arr.getAsJsonArray()) {
                    if (el == null || !el.isJsonObject()) {
                        continue;
                    }
                    JsonObject o = el.getAsJsonObject();
                    if (o.has("key") && o.get("key").isJsonPrimitive() && o.has("status") && o.get("status").isJsonPrimitive()) {
                        out.put(o.get("key").getAsString(), o.get("status").getAsInt());
                    }
                }
            }
        } catch (Exception e) {
            LOGGER.debug("[DungeonTrain] relay outbox: unparseable batch results; holding all. {}", e.toString());
        }
        return out;
    }

    /** Test seam: number of records still awaiting delivery. */
    public synchronized int pendingCount() {
        ensureLoaded();
        return pending.size();
    }

    /** Apply the relay's verdict: 2xx delivered (remove); transient kept; other non-2xx dropped as poison. */
    private void onResult(Item it, int status) {
        if (status >= 200 && status < 300) {
            remove(it.key());
        } else if (isRetryable(it.path(), status)) {
            LOGGER.debug("[DungeonTrain] relay outbox held {} -> HTTP {} (will retry).", it.path(), status);
        } else {
            LOGGER.warn("[DungeonTrain] relay outbox dropping {} -> HTTP {} (non-retryable).", it.path(), status);
            remove(it.key());
        }
    }

    /** Paths whose 404 means "relay not updated yet": held until it is (or {@link #MAX_AGE_MS}), not dropped. */
    static final String HELD_ON_404_PREFIX = "/hacks/";
    /** The archive's unlock and sort records: kept until the relay that stores them is deployed. */
    static final String HELD_ON_404_ARCHIVE = "/archive/";

    /** {@link #isRetryable(int)}, plus a 404 on a path held until the relay knows it and a 403 that wants a proof. */
    static boolean isRetryable(String path, int status) {
        return isRetryable(status) || (status == 403 && path != null && HELD_ON_403_PATHS.contains(path))
            || (status == 404 && path != null
            && (path.startsWith(HELD_ON_404_PREFIX) || path.startsWith(HELD_ON_404_ARCHIVE)));
    }

    /** A negative (network) result, request-timeout, rate-limit, or any 5xx is worth retrying later. */
    static boolean isRetryable(int status) {
        return status < 0 || status == 408 || status == 429 || status >= 500;
    }

    private synchronized void remove(String key) {
        if (pending.remove(key) != null) {
            save();
        }
    }

    /** Drop the oldest items of {@code path} beyond its {@link #capPath cap}, if it has one. */
    private void evictPath(String path) {
        Integer cap = pathCaps.get(path);
        if (cap == null) return;
        int over = pendingCount0(path) - cap;
        Iterator<Item> it = pending.values().iterator();
        while (over > 0 && it.hasNext()) {
            Item item = it.next();
            if (item.path().equals(path) && !inFlight.contains(item.key())) {
                it.remove();
                over--;
            }
        }
    }

    private int pendingCount0(String path) {
        int n = 0;
        for (Item it : pending.values()) {
            if (it.path().equals(path)) n++;
        }
        return n;
    }

    /** Drop items past {@link #MAX_AGE_MS}, then the oldest beyond {@link #MAX_ITEMS}. Returns true if changed. */
    private boolean evict() {
        boolean changed = false;
        long cutoff = nowMs.getAsLong() - MAX_AGE_MS;
        Iterator<Item> byAge = pending.values().iterator();
        while (byAge.hasNext()) {
            if (byAge.next().createdAtMs() < cutoff) {
                byAge.remove();
                changed = true;
            }
        }
        int dropped = 0;
        while (pending.size() > MAX_ITEMS) {
            String victim = fairVictim();
            if (victim == null) break; // everything left is in flight
            pending.remove(victim);
            dropped++;
        }
        if (dropped > 0) {
            changed = true;
            noteEvicted(dropped);
        }
        return changed;
    }

    /**
     * The item to drop when over the cap: the oldest one of the owner holding the most items of the kind
     * (path) holding the most. Ties go to the older group. In-flight items are never picked.
     */
    private String fairVictim() {
        Map<String, Integer> perPath = new java.util.HashMap<>();
        Map<String, Integer> perOwner = new java.util.HashMap<>();
        for (Item it : pending.values()) {
            if (inFlight.contains(it.key())) continue;
            perPath.merge(it.path(), 1, Integer::sum);
            perOwner.merge(it.path() + '\n' + it.owner(), 1, Integer::sum);
        }
        String path = null;
        int most = 0;
        for (Item it : pending.values()) { // oldest first, so a strict > keeps the older group on a tie
            Integer n = perPath.get(it.path());
            if (n != null && n > most) { most = n; path = it.path(); }
        }
        if (path == null) return null;
        String victim = null;
        most = 0;
        for (Item it : pending.values()) {
            if (!it.path().equals(path) || inFlight.contains(it.key())) continue;
            int n = perOwner.get(it.path() + '\n' + it.owner());
            if (n > most) { most = n; victim = it.key(); }
        }
        return victim;
    }

    private void noteEvicted(int dropped) {
        evictedSinceLog += dropped;
        long now = nowMs.getAsLong();
        if (now - lastEvictLogMs >= 60_000L) {
            LOGGER.warn("[DungeonTrain] relay outbox full: dropped {} queued record(s) from the fullest kind.",
                evictedSinceLog);
            lastEvictLogMs = now;
            evictedSinceLog = 0;
        }
    }

    // --- persistence (best-effort) ---

    private void ensureLoaded() {
        if (loaded) {
            return;
        }
        loaded = true;
        try {
            this.file = fileSupplier.get();
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] relay outbox: could not resolve store path: {}", t.toString());
            return;
        }
        if (file == null || !Files.exists(file)) {
            return;
        }
        try {
            String json = Files.readString(file, StandardCharsets.UTF_8);
            JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
            JsonElement arr = obj.get("pending");
            if (arr != null && arr.isJsonArray()) {
                for (JsonElement el : arr.getAsJsonArray()) {
                    if (el == null || !el.isJsonObject()) {
                        continue;
                    }
                    JsonObject o = el.getAsJsonObject();
                    String key = optString(o, "key");
                    String path = optString(o, "path");
                    String body = optString(o, "body");
                    long createdAtMs = optLong(o, "createdAtMs", nowMs.getAsLong());
                    if (key != null && path != null && !path.isBlank() && body != null && !body.isBlank()) {
                        pending.put(key, new Item(key, path, body, createdAtMs, optString(o, "owner")));
                    }
                }
            }
            evict();
            LOGGER.debug("[DungeonTrain] relay outbox: loaded {} queued record(s).", pending.size());
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] relay outbox: failed to read {}; starting empty.", file, e);
            pending.clear();
        }
    }

    private void save() {
        Path target = this.file;
        if (target == null) {
            return;
        }
        try {
            JsonArray arr = new JsonArray();
            for (Item it : pending.values()) {
                JsonObject o = new JsonObject();
                o.addProperty("key", it.key());
                o.addProperty("path", it.path());
                o.addProperty("body", it.body());
                o.addProperty("createdAtMs", it.createdAtMs());
                if (it.owner() != null) o.addProperty("owner", it.owner());
                arr.add(o);
            }
            JsonObject obj = new JsonObject();
            obj.add("pending", arr);
            if (target.getParent() != null) {
                Files.createDirectories(target.getParent());
            }
            Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
            Files.writeString(tmp, obj.toString(), StandardCharsets.UTF_8);
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] relay outbox: failed to write {}.", target, e);
        }
    }

    private static String optString(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : null;
    }

    private static long optLong(JsonObject o, String key, long fallback) {
        try {
            return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsLong() : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }

    private static Path defaultFile() {
        try {
            return new Located(
                PlayerDataPaths.dir(PlayerDataPaths.OUTBOX).resolve(NEW_FILE_NAME),
                PlayerDataPaths.configRoot().resolve(FILE_NAME)).read();
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] relay outbox: could not resolve config dir: {}", t.toString());
            return null;
        }
    }

    private static Sender defaultSender() {
        // Pin HTTP/1.1: the default h2c upgrade over plaintext http:// is dropped by a bare-Node
        // localhost relay (breaks local 127.0.0.1 testing). Harmless in prod — Apache proxies
        // HTTP/1.1 to the origin regardless. Matches the sibling relay reporters.
        HttpClient http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(CONNECT_TIMEOUT)
                .build();
        return (url, body) -> {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            return http.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                    .thenApply(HttpResponse::statusCode)
                    .exceptionally(e -> {
                        LOGGER.debug("[DungeonTrain] relay outbox POST {} failed: {}", url, e.toString());
                        return -1;
                    });
        };
    }

    private static BodySender defaultBodySender() {
        // Same HTTP/1.1 pinning + JSON content type as defaultSender(); the response body is kept so a
        // watched path's handler can read the relay's verdict. Network failure → status -1, null body.
        HttpClient http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(CONNECT_TIMEOUT)
                .build();
        return (url, body) -> {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            return http.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                    .thenApply(resp -> new RelayResponse(resp.statusCode(), resp.body()))
                    .exceptionally(e -> {
                        LOGGER.debug("[DungeonTrain] relay outbox POST {} failed: {}", url, e.toString());
                        return new RelayResponse(-1, null);
                    });
        };
    }

    private static BatchSender defaultBatchSender() {
        // Same HTTP/1.1 pinning as defaultSender(); NDJSON body, and the response body is kept so the
        // per-item {key,status} verdicts can be applied. Network failure → status -1, null body.
        HttpClient http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(CONNECT_TIMEOUT)
                .build();
        return (url, ndjson) -> {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Content-Type", "application/x-ndjson")
                    .POST(HttpRequest.BodyPublishers.ofString(ndjson))
                    .build();
            return http.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                    .thenApply(resp -> new RelayResponse(resp.statusCode(), resp.body()))
                    .exceptionally(e -> {
                        LOGGER.debug("[DungeonTrain] relay outbox batch POST {} failed: {}", url, e.toString());
                        return new RelayResponse(-1, null);
                    });
        };
    }
}

package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.PublicKey;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Asks the relay whether an admin chose to put one of this player's backed-up naps back, claims it once,
 * and reports what happened. The nap itself is checked and written by {@code nap.NapRestore}.
 *
 * <pre>
 * GET  &lt;relayBase&gt;/nap-restore/pending?uuid=&lt;no-dash uuid&gt;
 *   200 { "ok": true, "signed": "{v:1,kind:'nap-restore',uuid,exp,doc:{id,napId,slot,freePlay,sha256}}",
 *         "sig": "&lt;Ed25519&gt;", "blob": "&lt;the nap file, base64&gt;" }
 *   200 { "ok": true, "restore": null }
 *   The document is read only out of "signed" ({@link SignedRelayDoc}); the blob sits beside it and is
 *   trusted only when its SHA-256 is the signed one.
 * POST /nap-restore/claim { uuid, id, nonce }
 *   200 { "ok": true, "first": true, "signed": "{…kind:'nap-restore-claim',doc:{id,nonce}}", "sig" }
 *   The one-time go-ahead, asked for right before the nap is written.
 * POST /nap-restore/ack { uuid, id, state: "applied"|"refused", reason }
 * All three carry the player's proof when there is one ({@link RequestProof}).
 * </pre>
 */
public final class NapRestoreClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String KIND = "nap-restore";
    static final String CLAIM_KIND = "nap-restore-claim";
    static final String PENDING_PATH = "/nap-restore/pending";
    static final String CLAIM_PATH = "/nap-restore/claim";
    static final String ACK_PATH = "/nap-restore/ack";
    /** Seconds before each claim retry (same nonce, so a lost yes comes back the same). */
    private static final long[] CLAIM_RETRY_DELAYS_SECONDS = {3L, 8L};
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);
    // Pin HTTP/1.1 for local cleartext testing; see BookStatsClient.
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(8))
            .build();

    private NapRestoreClient() {}

    /** A restore the relay signed: which nap, its slot, Free Play or not, and the file it sent. */
    public record Offer(String id, UUID napId, String slot, boolean freePlay, String sha256, byte[] file) {}

    /** Fetch {@code player}'s waiting restore off-thread; {@code callback} runs on an HTTP thread, only for one. */
    public static void fetch(UUID player, Consumer<Offer> callback) {
        String base = DungeonTrain.relayBaseUrl();
        RequestProof.obtain(player, base).thenAccept(proof -> fetch(player, base, proof, callback));
    }

    static void fetch(UUID player, String base, SharedCarriageClient.OwnerProof proof, Consumer<Offer> callback) {
        try {
            HttpRequest req = RequestProof.addTo(HttpRequest.newBuilder(URI.create(
                        base + PENDING_PATH + "?uuid=" + noDashes(player))), proof)
                    .timeout(REQUEST_TIMEOUT)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString()).whenComplete((resp, err) -> {
                try {
                    if (err != null || resp.statusCode() / 100 != 2) {
                        LOGGER.debug("[DungeonTrain] nap restore fetch: {}", err != null ? err.toString() : "HTTP " + resp.statusCode());
                        return;
                    }
                    Offer offer = parse(resp.body(), player, System.currentTimeMillis(), null);
                    if (offer != null) callback.accept(offer);
                } catch (Throwable t) {
                    LOGGER.debug("[DungeonTrain] nap restore parse failed: {}", t.toString());
                }
            });
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] nap restore request failed to start: {}", t.toString());
        }
    }

    /**
     * The offer in a pending answer, or null unless its document is relay-signed for {@code player} and
     * well formed. {@code key} null means the relay's real key (and a dev build's test key). Never throws.
     */
    static Offer parse(String body, UUID player, long nowMs, PublicKey key) {
        try {
            JsonElement root = JsonParser.parseString(body);
            if (!root.isJsonObject()) return null;
            JsonObject o = root.getAsJsonObject();
            String uuid = noDashes(player);
            Optional<JsonObject> doc = key == null
                ? SignedRelayDoc.read(o, KIND, uuid, nowMs)
                : SignedRelayDoc.read(o, KIND, uuid, nowMs, key);
            if (doc.isEmpty() || !o.has("blob") || !o.get("blob").isJsonPrimitive()) return null;
            JsonObject d = doc.get();
            String id = d.get("id").getAsString();
            UUID napId = parseUuid(d.get("napId").getAsString());
            String slot = d.get("slot").getAsString();
            String sha = d.get("sha256").getAsString();
            boolean freePlay = d.has("freePlay") && d.get("freePlay").getAsBoolean();
            if (napId == null || id.isBlank() || slot.isBlank() || sha.length() != 64) return null;
            return new Offer(id, napId, slot, freePlay, sha, games.brennan.dungeontrain.util.StrictBase64.decode(o.get("blob").getAsString()));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * Ask for the one-time go-ahead for restore {@code id}. {@code callback} runs once, on an HTTP thread:
     * true only for a relay-signed yes to this very claim. Errors, 429 and 5xx retry with the same nonce.
     */
    public static void claim(UUID player, String id, String nonce, Consumer<Boolean> callback) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", noDashes(player));
        body.addProperty("id", id);
        body.addProperty("nonce", nonce);
        try {
            sendClaim(body, 0, callback);
        } catch (Throwable t) {
            LOGGER.info("[DungeonTrain] nap restore claim failed to start: {}", t.toString());
            callback.accept(false);
        }
    }

    private static void sendClaim(JsonObject body, int attempt, Consumer<Boolean> callback) {
        String base = DungeonTrain.relayBaseUrl();
        UUID player = RequestProof.uuidOf(body.toString());
        RequestProof.obtain(player, base).thenAccept(proof -> {
            try {
                sendClaim(body, attempt, callback, base, player, proof);
            } catch (Throwable t) {
                LOGGER.info("[DungeonTrain] nap restore claim failed to start: {}", t.toString());
                callback.accept(false);
            }
        });
    }

    /** One attempt. {@code proof} (may be null) goes on a copy: {@code body} is what the answer is checked against. */
    static void sendClaim(JsonObject body, int attempt, Consumer<Boolean> callback, String base, UUID player,
                          SharedCarriageClient.OwnerProof proof) {
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + CLAIM_PATH))
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(RequestProof.addTo(body.toString(), proof), StandardCharsets.UTF_8))
                .build();
        HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString()).whenComplete((resp, err) -> {
            boolean yes = false;
            try {
                boolean wantsProof = err == null && RequestProof.wantsProof(resp.body());
                if (wantsProof) RequestProof.refused(player, base, proof);
                boolean retryable = err != null || wantsProof || resp.statusCode() == 429 || resp.statusCode() >= 500;
                if (retryable && attempt < CLAIM_RETRY_DELAYS_SECONDS.length) {
                    CompletableFuture.delayedExecutor(CLAIM_RETRY_DELAYS_SECONDS[attempt], TimeUnit.SECONDS)
                        .execute(() -> sendClaim(body, attempt + 1, callback));
                    return;
                }
                yes = err == null && resp.statusCode() / 100 == 2
                    && claimAccepted(resp.body(), body, System.currentTimeMillis(), null);
                if (!yes) {
                    LOGGER.info("[DungeonTrain] nap restore claim {} refused: {}", body.get("id").getAsString(),
                        err != null ? err.toString() : "HTTP " + resp.statusCode());
                }
            } catch (Throwable t) {
                LOGGER.info("[DungeonTrain] nap restore claim answer unreadable: {}", t.toString());
            }
            callback.accept(yes);
        });
    }

    /** Whether {@code answer} is a relay-signed yes to the claim in {@code sent}. Never throws. */
    static boolean claimAccepted(String answer, JsonObject sent, long nowMs, PublicKey key) {
        try {
            JsonObject o = JsonParser.parseString(answer).getAsJsonObject();
            JsonElement first = o.get("first");
            if (first == null || !first.isJsonPrimitive() || !first.getAsJsonPrimitive().isBoolean() || !first.getAsBoolean()) {
                return false;
            }
            String uuid = sent.get("uuid").getAsString();
            Optional<JsonObject> doc = key == null
                ? SignedRelayDoc.read(o, CLAIM_KIND, uuid, nowMs)
                : SignedRelayDoc.read(o, CLAIM_KIND, uuid, nowMs, key);
            return doc.isPresent()
                && SignedRelayDoc.hasString(doc.get(), "id", sent.get("id").getAsString())
                && SignedRelayDoc.hasString(doc.get(), "nonce", sent.get("nonce").getAsString());
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Queue the answer through {@link RelayOutbox}, which retries. {@code reason} may be null. Never throws. */
    public static void ack(UUID player, String id, boolean applied, String reason) {
        RelayOutbox.get().enqueue(ACK_PATH, ackBody(player, id, applied, reason));
    }

    static String ackBody(UUID player, String id, boolean applied, String reason) {
        JsonObject o = new JsonObject();
        o.addProperty("uuid", noDashes(player));
        o.addProperty("id", id);
        o.addProperty("state", applied ? "applied" : "refused");
        if (reason != null && !reason.isBlank()) o.addProperty("reason", reason);
        return o.toString();
    }

    /** A fresh claim nonce: 32 lower-case hex characters. */
    public static String newNonce() {
        return InventoryRestoreClient.newNonce();
    }

    private static UUID parseUuid(String s) {
        try {
            String d = s.replace("-", "");
            if (d.length() != 32) return null;
            return new UUID(Long.parseUnsignedLong(d.substring(0, 16), 16), Long.parseUnsignedLong(d.substring(16), 16));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String noDashes(UUID u) {
        return u.toString().replace("-", "");
    }
}

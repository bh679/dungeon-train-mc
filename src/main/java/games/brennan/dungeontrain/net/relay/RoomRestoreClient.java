package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.util.StrictBase64;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.PublicKey;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Asks the relay whether an admin chose to put one of a player's saved tribute rooms back, claims it once, and
 * reports what happened (dp-relay {@code room-restores.js}). {@code portal.tribute.TributeRestoreEvents} does the rest.
 *
 * <pre>
 * GET  &lt;relayBase&gt;/room-restore/pending?uuid=&amp;key=&amp;place=&amp;hosted=0|1
 *   200 { "ok": true, "signed": "{v:1,kind:'room-restore',uuid,exp,doc:{id,key,sha256,pictures:{hash:sha256}}}",
 *         "sig": "&lt;Ed25519&gt;", "blob": "&lt;the room file, base64&gt;", "pictures": {"&lt;hash&gt;": "&lt;PNG, base64&gt;"} }
 *   200 { "ok": true, "restore": null }
 *   The document is read only out of "signed" ({@link SignedRelayDoc}); the files beside it are trusted only
 *   when their SHA-256 is the signed one.
 * POST /room-restore/claim { uuid, key, place, hosted, id, nonce }
 *   200 { "ok": true, "first": true, "signed": "{…kind:'room-restore-claim',doc:{id,nonce}}", "sig" }
 * POST /room-restore/ack { uuid, id, state: "applied"|"refused", reason, leftOut }
 * All three carry the player's proof when there is one ({@link RequestProof}).
 * </pre>
 */
public final class RoomRestoreClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String KIND = "room-restore";
    static final String CLAIM_KIND = "room-restore-claim";
    static final String PENDING_PATH = "/room-restore/pending";
    static final String CLAIM_PATH = "/room-restore/claim";
    static final String ACK_PATH = "/room-restore/ack";
    /** Seconds before each claim retry (same nonce, so a lost yes comes back the same). */
    private static final long[] CLAIM_RETRY_DELAYS_SECONDS = {3L, 8L};
    private static final Duration CLAIM_TIMEOUT = Duration.ofSeconds(20);
    /** Up to about 11 MB comes down. */
    private static final Duration FETCH_TIMEOUT = Duration.ofMinutes(5);
    // Pin HTTP/1.1 for local cleartext testing; see BookStatsClient.
    private static final HttpClient HTTP = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(8))
        .build();

    private RoomRestoreClient() {}

    /**
     * Whose room, under which key, for which game.
     *
     * @param place  this game folder's id ({@code backup.RoomBackups#place})
     * @param hosted this game is not the player's own: a server, or somebody's LAN world
     */
    public record Asker(UUID player, String key, String place, boolean hosted) {}

    /** A restore the relay signed: the files it sent, and the SHA-256 it signed for each. */
    public record Offer(String id, String key, byte[] room, String sha256, Map<String, byte[]> pictures,
                        Map<String, String> pictureShas) {}

    /** What came of asking. {@code answered} false: the relay couldn't be reached, so it is worth asking again. */
    public record Reply(boolean answered, @Nullable Offer offer) {}

    /** Ask for {@code who}'s waiting restore off-thread; {@code callback} runs once, on an HTTP thread. */
    public static void fetch(Asker who, Consumer<Reply> callback) {
        String base = DungeonTrain.relayBaseUrl();
        RequestProof.obtain(who.player(), base).whenComplete((proof, err) -> fetch(who, base, proof, callback));
    }

    static void fetch(Asker who, String base, SharedCarriageClient.OwnerProof proof, Consumer<Reply> callback) {
        try {
            HttpRequest req = RequestProof.addTo(HttpRequest.newBuilder(URI.create(base + PENDING_PATH + query(who))), proof)
                .timeout(FETCH_TIMEOUT)
                .header("Accept", "application/json")
                .GET()
                .build();
            HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString()).whenComplete((resp, err) -> {
                boolean ok = err == null && resp.statusCode() / 100 == 2;
                if (!ok) LOGGER.debug("[DungeonTrain] room restore fetch: {}", err != null ? err.toString() : "HTTP " + resp.statusCode());
                callback.accept(new Reply(ok, ok ? parse(resp.body(), who, System.currentTimeMillis(), null) : null));
            });
        } catch (RuntimeException e) {
            LOGGER.debug("[DungeonTrain] room restore request failed to start: {}", e.toString());
            callback.accept(new Reply(false, null));
        }
    }

    static String query(Asker who) {
        return "?uuid=" + noDashes(who.player()) + "&key=" + who.key() + "&place=" + who.place().replace("-", "")
            + "&hosted=" + (who.hosted() ? 1 : 0);
    }

    /**
     * The offer in a pending answer, or null unless its document is relay-signed for {@code who} and well formed.
     * {@code key} null means the relay's real key (and a dev build's test key). Never throws.
     */
    @Nullable
    static Offer parse(String body, Asker who, long nowMs, @Nullable PublicKey key) {
        try {
            JsonObject o = JsonParser.parseString(body).getAsJsonObject();
            String uuid = noDashes(who.player());
            Optional<JsonObject> doc = key == null
                ? SignedRelayDoc.read(o, KIND, uuid, nowMs)
                : SignedRelayDoc.read(o, KIND, uuid, nowMs, key);
            if (doc.isEmpty()) return null;
            JsonObject d = doc.get();
            String id = d.get("id").getAsString();
            String roomKey = d.get("key").getAsString();
            String sha = d.get("sha256").getAsString();
            if (id.isBlank() || !roomKey.equals(who.key()) || sha.length() != 64) return null;
            Map<String, String> shas = new HashMap<>();
            Map<String, byte[]> pictures = new HashMap<>();
            JsonObject sent = o.has("pictures") ? o.getAsJsonObject("pictures") : new JsonObject();
            for (Map.Entry<String, JsonElement> e : d.getAsJsonObject("pictures").entrySet()) {
                shas.put(e.getKey(), e.getValue().getAsString());
                pictures.put(e.getKey(), StrictBase64.decode(sent.get(e.getKey()).getAsString()));
            }
            return new Offer(id, roomKey, StrictBase64.decode(o.get("blob").getAsString()), sha, Map.copyOf(pictures), Map.copyOf(shas));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * Ask for the one-time go-ahead for restore {@code id}. {@code callback} runs once, on an HTTP thread:
     * true only for a relay-signed yes to this very claim. Errors, 429 and 5xx retry with the same nonce.
     */
    public static void claim(Asker who, String id, Consumer<Boolean> callback) {
        sendClaim(claimBody(who, id, InventoryRestoreClient.newNonce()), 0, callback);
    }

    static JsonObject claimBody(Asker who, String id, String nonce) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", noDashes(who.player()));
        body.addProperty("key", who.key());
        body.addProperty("place", who.place().replace("-", ""));
        body.addProperty("hosted", who.hosted());
        body.addProperty("id", id);
        body.addProperty("nonce", nonce);
        return body;
    }

    private static void sendClaim(JsonObject body, int attempt, Consumer<Boolean> callback) {
        String base = DungeonTrain.relayBaseUrl();
        UUID player = RequestProof.uuidOf(body.toString());
        RequestProof.obtain(player, base).whenComplete((proof, err) -> {
            try {
                sendClaim(body, attempt, callback, base, player, proof);
            } catch (RuntimeException e) {
                LOGGER.info("[DungeonTrain] room restore claim failed to start: {}", e.toString());
                callback.accept(false);
            }
        });
    }

    /** One attempt. {@code proof} (may be null) goes on a copy: {@code body} is what the answer is checked against. */
    static void sendClaim(JsonObject body, int attempt, Consumer<Boolean> callback, String base, UUID player,
                          SharedCarriageClient.OwnerProof proof) {
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + CLAIM_PATH))
            .timeout(CLAIM_TIMEOUT)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(RequestProof.addTo(body.toString(), proof), StandardCharsets.UTF_8))
            .build();
        HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString()).whenComplete((resp, err) -> {
            boolean wantsProof = err == null && RequestProof.wantsProof(resp.body());
            if (wantsProof) RequestProof.refused(player, base, proof);
            boolean retryable = err != null || wantsProof || resp.statusCode() == 429 || resp.statusCode() >= 500;
            if (retryable && attempt < CLAIM_RETRY_DELAYS_SECONDS.length) {
                CompletableFuture.delayedExecutor(CLAIM_RETRY_DELAYS_SECONDS[attempt], TimeUnit.SECONDS)
                    .execute(() -> sendClaim(body, attempt + 1, callback));
                return;
            }
            boolean yes = err == null && resp.statusCode() / 100 == 2 && claimAccepted(resp.body(), body, System.currentTimeMillis(), null);
            if (!yes) {
                LOGGER.info("[DungeonTrain] room restore claim {} refused: {}", body.get("id").getAsString(),
                    err != null ? err.toString() : "HTTP " + resp.statusCode());
            }
            callback.accept(yes);
        });
    }

    /** Whether {@code answer} is a relay-signed yes to the claim in {@code sent}. Never throws. */
    static boolean claimAccepted(String answer, JsonObject sent, long nowMs, @Nullable PublicKey key) {
        try {
            JsonObject o = JsonParser.parseString(answer).getAsJsonObject();
            if (!o.get("first").getAsBoolean()) return false;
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

    /** Queue the answer through {@link RelayOutbox}, which retries: the room is back, less {@code leftOut} items. */
    public static void applied(UUID player, String id, int leftOut) {
        RelayOutbox.get().enqueue(ACK_PATH, ackBody(player, id, null, leftOut));
    }

    /** Queue the answer: it was not put back, and why. */
    public static void refused(UUID player, String id, String reason) {
        RelayOutbox.get().enqueue(ACK_PATH, ackBody(player, id, reason, 0));
    }

    static String ackBody(UUID player, String id, @Nullable String refusal, int leftOut) {
        JsonObject o = new JsonObject();
        o.addProperty("uuid", noDashes(player));
        o.addProperty("id", id);
        o.addProperty("state", refusal == null ? "applied" : "refused");
        if (refusal != null) o.addProperty("reason", refusal);
        if (leftOut > 0) o.addProperty("leftOut", leftOut);
        return o.toString();
    }

    private static String noDashes(UUID u) {
        return u.toString().replace("-", "");
    }
}

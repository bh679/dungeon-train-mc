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
import java.net.http.HttpRequest;
import java.security.PublicKey;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Asks the relay whether an admin chose to put one of a player's saved tribute rooms back, claims it once, and
 * reports what happened (dp-relay {@code room-restores.js}). {@code portal.tribute.TributeRestoreEvents} does the rest.
 *
 * <pre>
 * GET  &lt;relayBase&gt;/room-restore/pending?uuid=&amp;key=&amp;place=&amp;hosted=0|1&amp;edits=1
 *   200 { "ok": true, "signed": "{v:1,kind:'room-restore',uuid,exp,doc:{id,key,sha256,pictures:{hash:sha256}}}",
 *         "sig": "&lt;Ed25519&gt;", "blob": "&lt;the room file, base64&gt;", "pictures": {"&lt;hash&gt;": "&lt;PNG, base64&gt;"} }
 *   200 { "ok": true, "restore": null }
 *   The document is read only out of "signed" ({@link SignedRelayDoc}); the files beside it are trusted only
 *   when their SHA-256 is the signed one.
 *   An edit's doc also has mode:'edit', baseRev and baseAt: the save it was made from ({@link Base}).
 * POST /room-restore/claim { uuid, key, place, hosted, edits, id, nonce }
 *   200 { "ok": true, "first": true, "signed": "{…kind:'room-restore-claim',doc:{id,nonce}}", "sig" }
 * POST /room-restore/ack { uuid, id, state: "applied"|"refused", reason, leftOut }
 * All three carry the player's proof when there is one ({@link RequestProof}).
 * </pre>
 */
public final class RoomRestoreClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String KIND = "room-restore";
    private static final String MODE_EDIT = "edit";
    static final String CLAIM_KIND = "room-restore-claim";
    static final String PENDING_PATH = "/room-restore/pending";
    static final String CLAIM_PATH = "/room-restore/claim";
    static final String ACK_PATH = "/room-restore/ack";
    static final SignedRelayClaim CLAIM = new SignedRelayClaim("room restore", CLAIM_PATH, CLAIM_KIND,
        Duration.ofSeconds(20), SignedRelayClaim.RESTORE_RETRY_DELAYS, List.of("id", "nonce"));
    /** Up to about 11 MB comes down. */
    private static final Duration FETCH_TIMEOUT = Duration.ofMinutes(5);
    private static final RelayConnection RELAY = new RelayConnection("room restores", Duration.ofSeconds(8));

    private RoomRestoreClient() {}

    /**
     * Whose room, under which key, for which game.
     *
     * @param place  this game folder's id ({@code backup.RoomBackups#place})
     * @param hosted this game is not the player's own: a server, or somebody's LAN world
     */
    public record Asker(UUID player, String key, String place, boolean hosted) {}

    /** The save an edit was made from, by its number and time: the only one it may replace. */
    public record Base(int revision, long savedAtMs) {}

    /**
     * A restore the relay signed: the files it sent, and the SHA-256 it signed for each.
     *
     * @param base the save this is an edit of, or null for a lost room being put back
     */
    public record Offer(String id, String key, byte[] room, String sha256, Map<String, byte[]> pictures,
                        Map<String, String> pictureShas, @Nullable Base base) {}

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
            RELAY.sendAsync(req, false).whenComplete((resp, err) -> {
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
        return "?uuid=" + InventoryRestoreClient.noDashes(who.player()) + "&key=" + who.key() + "&place=" + who.place().replace("-", "")
            + "&hosted=" + (who.hosted() ? 1 : 0) + "&edits=1";
    }

    /**
     * The offer in a pending answer, or null unless its document is relay-signed for {@code who} and well formed.
     * {@code key} null means the relay's real key (and a dev build's test key). Never throws.
     */
    @Nullable
    static Offer parse(String body, Asker who, long nowMs, @Nullable PublicKey key) {
        try {
            JsonObject o = JsonParser.parseString(body).getAsJsonObject();
            String uuid = InventoryRestoreClient.noDashes(who.player());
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
            return new Offer(id, roomKey, StrictBase64.decode(o.get("blob").getAsString()), sha, Map.copyOf(pictures), Map.copyOf(shas), base(d));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The save {@code doc} is an edit of, or null when it says no mode. Throws on a mode this game doesn't know. */
    @Nullable
    private static Base base(JsonObject doc) {
        if (!doc.has("mode")) return null;
        if (!MODE_EDIT.equals(doc.get("mode").getAsString())) throw new IllegalArgumentException("unknown room restore mode");
        return new Base(doc.get("baseRev").getAsInt(), doc.get("baseAt").getAsLong());
    }

    /**
     * Ask for the one-time go-ahead for restore {@code id}. {@code callback} runs once, on an HTTP thread:
     * true only for a relay-signed yes to this very claim. Errors, 429 and 5xx retry with the same nonce.
     */
    public static void claim(Asker who, String id, Consumer<Boolean> callback) {
        CLAIM.send(claimBody(who, id, InventoryRestoreClient.newNonce()), callback);
    }

    static JsonObject claimBody(Asker who, String id, String nonce) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", InventoryRestoreClient.noDashes(who.player()));
        body.addProperty("key", who.key());
        body.addProperty("place", who.place().replace("-", ""));
        body.addProperty("hosted", who.hosted());
        body.addProperty("edits", true);
        body.addProperty("id", id);
        body.addProperty("nonce", nonce);
        return body;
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
        o.addProperty("uuid", InventoryRestoreClient.noDashes(player));
        o.addProperty("id", id);
        o.addProperty("state", refusal == null ? "applied" : "refused");
        if (refusal != null) o.addProperty("reason", refusal);
        if (leftOut > 0) o.addProperty("leftOut", leftOut);
        return o.toString();
    }
}

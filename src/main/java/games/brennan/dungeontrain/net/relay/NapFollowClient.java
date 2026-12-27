package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonArray;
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
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Asks the relay which saved run belongs on this computer (dp-relay {@code nap-follow.js}): a saved run
 * follows its player, one computer at a time.
 *
 * <pre>
 * POST /nap-follow/sync { v:1, uuid, tag, waiting:[{slot, napId}], proof:{name, serverId} }
 *   200 { "ok": true,
 *         "offer": { "signed": "{…kind:'nap-restore',doc:{id,napId,slot,freePlay,sha256,auto,fromOther}}", "sig", "blob" },
 *         "moved": { "signed": "{…kind:'nap-moved',doc:{tag,napIds:[…]}}", "sig" } }
 * </pre>
 *
 * <p>{@code tag} names this computer ({@code data.InstallTag}); {@code waiting} is the naps that can wake
 * here. The offer is an ordinary restore ({@link NapRestoreClient.Offer}, {@code auto}), claimed and
 * answered through {@link NapRestoreClient}. The moved list names naps waiting here that another computer
 * now holds; it is only believed when signed for this player and this very tag. Proof of the account is
 * required, so without one nothing is asked. An older relay answers 404 and nothing happens.</p>
 */
public final class NapFollowClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final int SCHEMA = 1;
    static final String PATH = "/nap-follow/sync";
    static final String MOVED_KIND = "nap-moved";
    /** The relay refuses a longer list. */
    static final int MAX_WAITING = 16;
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);
    // Pin HTTP/1.1 for local cleartext testing; see BookStatsClient.
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(8))
            .build();

    private NapFollowClient() {}

    /** A nap that can wake on this computer. */
    public record Waiting(String slot, UUID napId) {}

    /** What the relay answered: a nap to put here (or null), and the waiting naps that moved away. */
    public record Result(NapRestoreClient.Offer offer, Set<UUID> moved) {
        static final Result NOTHING = new Result(null, Set.of());

        public boolean isEmpty() {
            return offer == null && moved.isEmpty();
        }
    }

    /**
     * Ask off-thread. {@code callback} runs on an HTTP thread, only when the relay had something to say.
     * Never throws.
     */
    public static void sync(UUID player, String tag, List<Waiting> waiting, Consumer<Result> callback) {
        String base = DungeonTrain.relayBaseUrl();
        RequestProof.obtain(player, base).thenAccept(proof -> {
            if (proof == null) {
                LOGGER.debug("[DungeonTrain] nap follow: no proof of the account, not asking");
                return;
            }
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(base + PATH))
                        .timeout(REQUEST_TIMEOUT)
                        .header("Content-Type", "application/json")
                        .header("Accept", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(
                            RequestProof.addTo(body(player, tag, waiting), proof), StandardCharsets.UTF_8))
                        .build();
                HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString()).whenComplete((resp, err) -> {
                    try {
                        if (err != null || resp.statusCode() / 100 != 2) {
                            LOGGER.debug("[DungeonTrain] nap follow: {}", err != null ? err.toString() : "HTTP " + resp.statusCode());
                            return;
                        }
                        Result result = parse(resp.body(), player, tag, System.currentTimeMillis(), null);
                        if (!result.isEmpty()) callback.accept(result);
                    } catch (Throwable t) {
                        LOGGER.debug("[DungeonTrain] nap follow answer failed: {}", t.toString());
                    }
                });
            } catch (Throwable t) {
                LOGGER.debug("[DungeonTrain] nap follow request failed to start: {}", t.toString());
            }
        });
    }

    /** The request body, without the proof. Pure. */
    static String body(UUID player, String tag, List<Waiting> waiting) {
        JsonObject o = new JsonObject();
        o.addProperty("v", SCHEMA);
        o.addProperty("uuid", NapRestoreClient.noDashes(player));
        o.addProperty("tag", tag);
        JsonArray list = new JsonArray();
        for (Waiting w : waiting.subList(0, Math.min(waiting.size(), MAX_WAITING))) {
            JsonObject e = new JsonObject();
            e.addProperty("slot", w.slot());
            e.addProperty("napId", w.napId().toString());
            list.add(e);
        }
        o.add("waiting", list);
        return o.toString();
    }

    /**
     * What an answer holds. Each half is taken only when relay-signed for {@code player}; the moved list
     * also has to name {@code tag}, so an answer made for one computer voids nothing on another.
     * {@code key} null means the relay's real key (and a dev build's test key). Never throws.
     */
    static Result parse(String body, UUID player, String tag, long nowMs, PublicKey key) {
        try {
            JsonElement root = JsonParser.parseString(body);
            if (!root.isJsonObject()) return Result.NOTHING;
            JsonObject o = root.getAsJsonObject();
            NapRestoreClient.Offer offer = o.has("offer") && o.get("offer").isJsonObject()
                ? NapRestoreClient.parse(o.getAsJsonObject("offer"), player, nowMs, key) : null;
            // Only a restore the relay queued itself belongs on this path.
            if (offer != null && !offer.auto()) offer = null;
            Set<UUID> moved = o.has("moved") && o.get("moved").isJsonObject()
                ? moved(o.getAsJsonObject("moved"), player, tag, nowMs, key) : Set.of();
            return new Result(offer, moved);
        } catch (RuntimeException e) {
            return Result.NOTHING;
        }
    }

    private static Set<UUID> moved(JsonObject reply, UUID player, String tag, long nowMs, PublicKey key) {
        String uuid = NapRestoreClient.noDashes(player);
        Optional<JsonObject> doc = key == null
            ? SignedRelayDoc.read(reply, MOVED_KIND, uuid, nowMs)
            : SignedRelayDoc.read(reply, MOVED_KIND, uuid, nowMs, key);
        if (doc.isEmpty() || !SignedRelayDoc.hasString(doc.get(), "tag", tag)) return Set.of();
        JsonElement ids = doc.get().get("napIds");
        if (ids == null || !ids.isJsonArray()) return Set.of();
        Set<UUID> out = new HashSet<>();
        for (JsonElement e : ids.getAsJsonArray()) {
            UUID id = e.isJsonPrimitive() ? NapRestoreClient.parseUuid(e.getAsString()) : null;
            if (id != null) out.add(id);
        }
        return Set.copyOf(out);
    }
}

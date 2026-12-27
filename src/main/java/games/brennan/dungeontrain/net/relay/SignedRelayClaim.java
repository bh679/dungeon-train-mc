package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.PublicKey;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Asks the relay for the one-time go-ahead to apply something an admin queued for a player: a POST of
 * {@code {uuid, id, nonce, …}} that only a relay-signed {@code first:true} over that very claim says yes to.
 * Errors, 429, 5xx and "not without a proof" are sent again with the same nonce, so a lost yes comes back
 * the same. Anything else is a no.
 *
 * <p>Direct, not through {@link RelayOutbox}: a late claim is how a restore could apply twice.</p>
 *
 * @param label     what is claimed, for the log ("room restore")
 * @param path      the claim's path on the relay
 * @param kind      the signed answer's {@link SignedRelayDoc} kind
 * @param timeout   how long one try may take
 * @param delays    the wait before each retry
 * @param mustMatch the body's fields the signed answer must repeat
 */
record SignedRelayClaim(String label, String path, String kind, Duration timeout, List<Duration> delays,
                        List<String> mustMatch) {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final List<Duration> RESTORE_RETRY_DELAYS = List.of(Duration.ofSeconds(3), Duration.ofSeconds(8));

    private static final RelayConnection RELAY = new RelayConnection("claims", Duration.ofSeconds(8));

    SignedRelayClaim {
        delays = List.copyOf(delays);
        mustMatch = List.copyOf(mustMatch);
    }

    /** Claim {@code body} off-thread; {@code callback} runs exactly once, true only for a signed yes. Never throws. */
    void send(JsonObject body, Consumer<Boolean> callback) {
        send(body, DungeonTrain::relayBaseUrl, callback);
    }

    /** {@link #send} with the relay given (asked for again on each try). */
    void send(JsonObject body, Supplier<String> relayBase, Consumer<Boolean> callback) {
        UUID player = RequestProof.uuidOf(body.toString());
        RetryingSend.send(() -> attempt(body, relayBase.get(), player), resp -> RequestProof.wantsProof(resp.body()), delays)
            .whenComplete((resp, err) -> {
                boolean yes = err == null && resp.statusCode() / 100 == 2
                    && accepted(resp.body(), body, System.currentTimeMillis(), null);
                if (!yes) {
                    LOGGER.info("[DungeonTrain] {} claim {} refused: {}", label, body.get("id").getAsString(),
                        err != null ? err.toString() : "HTTP " + resp.statusCode());
                }
                callback.accept(yes);
            });
    }

    /** One try. The proof goes on a copy: {@code body} is what the answer is checked against. */
    private CompletableFuture<HttpResponse<String>> attempt(JsonObject body, String base, UUID player) {
        return RequestProof.obtain(player, base).thenCompose(proof -> {
            HttpRequest req = HttpRequest.newBuilder(URI.create(base + path))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(RequestProof.addTo(body.toString(), proof), StandardCharsets.UTF_8))
                .build();
            // Never resent on a dead connection: the retries above are the only ones the relay sees.
            return RELAY.sendAsync(req, false).thenApply(resp -> {
                if (RequestProof.wantsProof(resp.body())) RequestProof.refused(player, base, proof);
                return resp;
            });
        });
    }

    /**
     * Whether {@code answer} is a relay-signed yes to the claim in {@code sent}: this kind, this player and
     * every {@link #mustMatch} field the same. {@code key} null means the relay's real key (and a dev build's
     * test key). Never throws.
     */
    boolean accepted(String answer, JsonObject sent, long nowMs, @Nullable PublicKey key) {
        try {
            JsonObject o = JsonParser.parseString(answer).getAsJsonObject();
            JsonElement first = o.get("first");
            if (first == null || !first.isJsonPrimitive() || !first.getAsJsonPrimitive().isBoolean() || !first.getAsBoolean()) {
                return false;
            }
            String uuid = sent.get("uuid").getAsString();
            Optional<JsonObject> doc = key == null
                ? SignedRelayDoc.read(o, kind, uuid, nowMs)
                : SignedRelayDoc.read(o, kind, uuid, nowMs, key);
            return doc.isPresent() && mustMatch.stream()
                .allMatch(field -> SignedRelayDoc.hasString(doc.get(), field, sent.get(field).getAsString()));
        } catch (RuntimeException e) {
            return false;
        }
    }
}

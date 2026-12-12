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
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Asks the relay whether a flagged item an echo just died with may drop ({@code POST /hacked-items/claim}).
 * Fail-closed: only a 2xx {@code {first:true}} is a yes. Errors, timeouts and odd bodies are retried
 * a couple of times inside the caller's deadline, then give up silently (the caller destroys the item).
 *
 * <p>Retries resend the same {@code claimId}. If the relay recorded the release but the answer was
 * lost, the retry gets the same yes back rather than a "released" no.</p>
 *
 * <p>Direct, not through {@link RelayOutbox}: the outbox delivers late (next flush, next launch), and
 * a late claim is exactly how one item could be released twice.</p>
 *
 * <p>On a release build a yes must also be signed by the relay ({@link SignedRelayDoc}, kind
 * {@value #KIND}) over this very claim: claim id, item key and player. Unsigned or mismatched is a no.</p>
 */
public final class HackedEchoClaimClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String KIND = "hacked-claim";

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private static final Duration CLAIM_TIMEOUT = Duration.ofSeconds(5);
    /** Seconds before each retry; all of them fit inside {@code HackedDropClaims}'s 30 s deadline. */
    static final long[] RETRY_DELAYS_SECONDS = {3L, 8L};

    private HackedEchoClaimClient() {}

    /** Off-thread; {@code onYes} runs on the HTTP thread when the relay says this is the first release. */
    public static void claim(UUID claimId, String key, UUID byUuid, int recordId, Runnable onYes) {
        try {
            send(body(claimId, key, byUuid, recordId), 0, onYes);
        } catch (Throwable t) {
            LOGGER.info("[DungeonTrain] echo item claim failed to start: {}", t.toString());
        }
    }

    private static void send(JsonObject body, int attempt, Runnable onYes) {
        HttpRequest req = HttpRequest.newBuilder(URI.create(DungeonTrain.relayBaseUrl() + "/hacked-items/claim"))
                .timeout(CLAIM_TIMEOUT)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                .build();
        HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString()).whenComplete((resp, err) -> {
            try {
                if (err != null) {
                    retry(body, attempt, onYes, err.toString());
                    return;
                }
                int status = resp.statusCode();
                if (status == 429 || status >= 500) {
                    retry(body, attempt, onYes, "HTTP " + status);
                    return;
                }
                if (status / 100 == 2
                        && accepts(resp.body(), body, DungeonTrain.isDevBuild(), System.currentTimeMillis())) {
                    onYes.run();
                }
            } catch (Throwable t) {
                LOGGER.info("[DungeonTrain] echo item claim answer unreadable: {}", t.toString());
            }
        });
    }

    private static void retry(JsonObject body, int attempt, Runnable onYes, String reason) {
        if (attempt >= RETRY_DELAYS_SECONDS.length) {
            LOGGER.info("[DungeonTrain] echo item claim gave up after {} tries: {}", attempt + 1, reason);
            return;
        }
        CompletableFuture.delayedExecutor(RETRY_DELAYS_SECONDS[attempt], TimeUnit.SECONDS).execute(() -> {
            try {
                send(body, attempt + 1, onYes);
            } catch (Throwable t) {
                LOGGER.info("[DungeonTrain] echo item claim retry failed to start: {}", t.toString());
            }
        });
    }

    /** The claim body; uuids go bare, as every relay claim sends them. */
    static JsonObject body(UUID claimId, String key, UUID byUuid, int recordId) {
        JsonObject body = new JsonObject();
        body.addProperty("claimId", claimId.toString());
        body.addProperty("key", key);
        body.addProperty("byUuid", byUuid.toString().replace("-", ""));
        body.addProperty("recordId", recordId);
        return body;
    }

    /**
     * Whether {@code answer} lets the item drop: {@code first:true}, and on a release build a relay
     * signature over the claim in {@code sent}. Never throws.
     */
    static boolean accepts(String answer, JsonObject sent, boolean devBuild, long nowMs) {
        try {
            if (!isFirst(answer)) return false;
            if (devBuild) return true;
            return signedFor(JsonParser.parseString(answer).getAsJsonObject(), sent, nowMs, null);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The signature half of {@link #accepts}; {@code key} null means the relay's real key. */
    static boolean signedFor(JsonObject answer, JsonObject sent, long nowMs, java.security.PublicKey key) {
        String uuid = sent.get("byUuid").getAsString();
        java.util.Optional<JsonObject> doc = key == null
            ? SignedRelayDoc.read(answer, KIND, uuid, nowMs)
            : SignedRelayDoc.read(answer, KIND, uuid, nowMs, key);
        return doc.isPresent()
            && SignedRelayDoc.hasString(doc.get(), "claimId", sent.get("claimId").getAsString().toLowerCase(java.util.Locale.ROOT))
            && SignedRelayDoc.hasString(doc.get(), "key", sent.get("key").getAsString().toLowerCase(java.util.Locale.ROOT));
    }

    /** True only for a JSON object whose {@code first} is boolean {@code true}. */
    static boolean isFirst(String body) {
        if (body == null) return false;
        JsonElement root = JsonParser.parseString(body);
        if (!root.isJsonObject()) return false;
        JsonElement first = root.getAsJsonObject().get("first");
        return first != null && first.isJsonPrimitive() && first.getAsJsonPrimitive().isBoolean()
                && first.getAsBoolean();
    }
}

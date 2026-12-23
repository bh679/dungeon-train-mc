package games.brennan.dungeontrain.net.relay;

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
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Tells the relay an echo is dropping gear and asks which drop of that echo this is, and, when its own
 * Mending gear is among it, whether that may keep Mending ({@code POST /echo-drops/claim}). The same shape as {@link HackedEchoClaimClient}: direct rather
 * than through the outbox, a retry resends the same {@code claimId}, and on a release build a yes must
 * be signed over this very claim. The number is only shown, so it isn't.
 */
public final class EchoDropClaimClient {

    /** {@code UNANSWERED} covers everything that is not a clear answer; the echo stays unspent locally. */
    public enum Mending { FIRST, ALREADY_DROPPED, UNANSWERED }

    /** {@code serial} is this drop's number, 1 for the echo's first anywhere. */
    public record Answer(Mending mending, OptionalInt serial) {
        public static final Answer NONE = new Answer(Mending.UNANSWERED, OptionalInt.empty());
    }

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String KIND = "mending-claim";
    static final Duration TRY_TIMEOUT = Duration.ofSeconds(4);
    static final long RETRY_DELAY_SECONDS = 1L;
    static final int TRIES = 2;

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(TRY_TIMEOUT)
            .build();

    private EchoDropClaimClient() {}

    /** Off-thread; {@code onAnswer} runs exactly once, on another thread. */
    public static void claim(UUID claimId, String key, UUID byUuid, boolean mending, Consumer<Answer> onAnswer) {
        try {
            send(body(claimId, key, byUuid, mending), 1, onAnswer);
        } catch (RuntimeException e) {
            LOGGER.info("[DungeonTrain] echo drop claim failed to start: {}", e.toString());
            onAnswer.accept(Answer.NONE);
        }
    }

    private static void send(JsonObject body, int attempt, Consumer<Answer> onAnswer) {
        HttpRequest req = HttpRequest.newBuilder(URI.create(DungeonTrain.relayBaseUrl() + "/echo-drops/claim"))
                .timeout(TRY_TIMEOUT)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                .build();
        HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString()).whenComplete((resp, err) -> {
            boolean retryable = err != null || resp.statusCode() == 429 || resp.statusCode() >= 500;
            if (retryable && attempt < TRIES) {
                CompletableFuture.delayedExecutor(RETRY_DELAY_SECONDS, TimeUnit.SECONDS)
                        .execute(() -> send(body, attempt + 1, onAnswer));
                return;
            }
            if (retryable || resp.statusCode() / 100 != 2) {
                LOGGER.info("[DungeonTrain] echo drop claim unanswered: {}",
                        err != null ? err.toString() : "HTTP " + resp.statusCode());
                onAnswer.accept(Answer.NONE);
                return;
            }
            onAnswer.accept(read(resp.body(), body, DungeonTrain.isDevBuild(), System.currentTimeMillis()));
        });
    }

    static JsonObject body(UUID claimId, String key, UUID byUuid, boolean mending) {
        JsonObject body = new JsonObject();
        body.addProperty("claimId", claimId.toString());
        body.addProperty("key", key);
        body.addProperty("byUuid", byUuid.toString().replace("-", ""));
        body.addProperty("mending", mending);
        return body;
    }

    /** What {@code answer} says about the claim {@code sent}. Never throws. */
    static Answer read(String answer, JsonObject sent, boolean devBuild, long nowMs) {
        try {
            JsonObject reply = JsonParser.parseString(answer).getAsJsonObject();
            return new Answer(mending(answer, reply, sent, devBuild, nowMs), serial(reply));
        } catch (RuntimeException e) {
            return Answer.NONE;
        }
    }

    private static Mending mending(String answer, JsonObject reply, JsonObject sent, boolean devBuild, long nowMs) {
        if (!reply.has("first")) return Mending.UNANSWERED;
        if (!HackedEchoClaimClient.isFirst(answer)) return Mending.ALREADY_DROPPED;
        return devBuild || signedFor(reply, sent, nowMs, null) ? Mending.FIRST : Mending.UNANSWERED;
    }

    private static OptionalInt serial(JsonObject reply) {
        int serial = reply.has("serial") ? reply.get("serial").getAsInt() : 0;
        return serial > 0 ? OptionalInt.of(serial) : OptionalInt.empty();
    }

    /** The signature half of {@link #read}; {@code key} null means the relay's real key. */
    static boolean signedFor(JsonObject reply, JsonObject sent, long nowMs, PublicKey key) {
        String uuid = sent.get("byUuid").getAsString();
        Optional<JsonObject> doc = key == null
            ? SignedRelayDoc.read(reply, KIND, uuid, nowMs)
            : SignedRelayDoc.read(reply, KIND, uuid, nowMs, key);
        return doc.isPresent()
            && SignedRelayDoc.hasString(doc.get(), "claimId", sent.get("claimId").getAsString().toLowerCase(Locale.ROOT))
            && SignedRelayDoc.hasString(doc.get(), "key", sent.get("key").getAsString());
    }
}

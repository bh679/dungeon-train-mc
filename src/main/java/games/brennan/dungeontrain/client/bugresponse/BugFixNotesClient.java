package games.brennan.dungeontrain.client.bugresponse;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.client.chat.RelayChatClient;
import games.brennan.dungeontrain.net.relay.RelayTarget;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Whether the relay tells this player when a bug they reported is fixed: its {@code /bug-fix-notes/prefs},
 * set from the Account tab of Options → Dungeon Train. The relay is the source of truth, since it writes
 * the message; a player it has never heard from is on.
 *
 * <p>Every call resolves off-thread and never throws; failures come back as {@code ok == false}.</p>
 */
public final class BugFixNotesClient {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final HttpClient HTTP = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(8))
        .build();
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);
    private static final String PATH = "/bug-fix-notes/prefs";

    /** The relay's answer; {@code ok == false} means nothing usable came back. */
    public record Prefs(boolean ok, boolean notes) {
        static final Prefs FAILED = new Prefs(false, true);
    }

    private BugFixNotesClient() {}

    /** The player's current choice; {@link Prefs#FAILED} without consent or on failure. */
    public static CompletableFuture<Prefs> get() {
        String uuid = ownUuid();
        if (uuid == null) return CompletableFuture.completedFuture(Prefs.FAILED);
        return send(() -> HttpRequest.newBuilder(URI.create(RelayTarget.live() + PATH + "?uuid=" + uuid))
            .timeout(REQUEST_TIMEOUT)
            .GET()
            .build());
    }

    /** Turn the messages on or off. */
    public static CompletableFuture<Prefs> set(boolean notes) {
        JsonObject body = buildPayload(ownUuid(), notes);
        if (body == null) return CompletableFuture.completedFuture(Prefs.FAILED);
        return send(() -> HttpRequest.newBuilder(URI.create(RelayTarget.live() + PATH))
            .timeout(REQUEST_TIMEOUT)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
            .build());
    }

    private static CompletableFuture<Prefs> send(java.util.function.Supplier<HttpRequest> request) {
        try {
            return HTTP.sendAsync(request.get(), HttpResponse.BodyHandlers.ofString())
                .thenApply(resp -> parse(resp.statusCode(), resp.body()))
                .exceptionally(BugFixNotesClient::failed);
        } catch (RuntimeException e) {
            return CompletableFuture.completedFuture(failed(e));
        }
    }

    private static Prefs failed(Throwable t) {
        LOGGER.debug("[DungeonTrain] Bug fix messages request failed: {}", t.toString());
        return Prefs.FAILED;
    }

    /** This player's undashed profile uuid, or {@code null} without a signed-in user or developer chat. */
    private static String ownUuid() {
        Minecraft mc = Minecraft.getInstance();
        UUID uuid = mc != null && mc.getUser() != null ? mc.getUser().getProfileId() : null;
        if (uuid == null || !RelayChatClient.canConnect()) return null;
        return uuid.toString().replace("-", "");
    }

    /** The POST body; {@code null} without a uuid. */
    static JsonObject buildPayload(String uuid, boolean notes) {
        if (uuid == null || uuid.isEmpty()) return null;
        JsonObject body = new JsonObject();
        body.addProperty("uuid", uuid);
        body.addProperty("notes", notes);
        return body;
    }

    /** 2xx with a boolean {@code notes} succeeds; anything else fails. */
    static Prefs parse(int status, String body) {
        if (status / 100 != 2 || body == null) return Prefs.FAILED;
        try {
            JsonElement root = JsonParser.parseString(body);
            JsonElement notes = root.isJsonObject() ? root.getAsJsonObject().get("notes") : null;
            if (notes == null || !notes.isJsonPrimitive() || !notes.getAsJsonPrimitive().isBoolean()) return Prefs.FAILED;
            return new Prefs(true, notes.getAsBoolean());
        } catch (RuntimeException e) {
            return Prefs.FAILED;
        }
    }
}

package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.backup.BackupProof;
import games.brennan.dungeontrain.client.VersionInfo;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

/**
 * Tells the relay a session has started on this computer ({@code POST /vault/open}, dp-relay
 * {@code player-vault.js}), for {@link games.brennan.dungeontrain.vault.VaultWatch}. The relay only takes it with
 * the player's own proof ({@link BackupProof}), so nothing is sent for anyone but this client's signed-in account.
 *
 * <p>Watching only: the answer is logged and nothing else is done with it. One try, blocking, on the caller's
 * worker thread. An older relay's 404, a refusal or a failure is simply nothing.</p>
 */
public final class VaultOpenClient {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);
    static final String PATH = "/vault/open";
    private static final int SCHEMA = 1;

    private VaultOpenClient() {}

    /** Send {@code body} with this client's proof; nothing at all when it has none to give. Blocking. Never throws. */
    public static void open(String baseUrl, JsonObject body) {
        try {
            String proven = BackupProof.withProof(body.toString(), baseUrl);
            if (!hasProof(proven)) return; // someone else's account (a LAN guest), offline, or no consent
            HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + PATH))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(proven, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() / 100 != 2) {
                LOGGER.info("[DungeonTrain] vault open -> HTTP {}", resp.statusCode());
                return;
            }
            String said = summary(resp.body());
            if (said != null) LOGGER.info("[DungeonTrain] Vault ({}): {}", body.get("difficulty").getAsString(), said);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            LOGGER.info("[DungeonTrain] vault open failed: {}", e.toString());
        }
    }

    /** {@code base} null: the relay has given this computer no number for that vault yet. */
    public static JsonObject body(UUID player, String tag, String difficulty, @Nullable Long base) {
        JsonObject body = new JsonObject();
        body.addProperty("v", SCHEMA);
        body.addProperty("uuid", player.toString().replace("-", ""));
        body.addProperty("tag", tag);
        body.addProperty("difficulty", difficulty);
        if (base != null) body.addProperty("base", base);
        body.addProperty("modVersion", VersionInfo.VERSION);
        return body;
    }

    static boolean hasProof(String body) {
        return JsonParser.parseString(body).getAsJsonObject().has("proof");
    }

    /** One log line for the relay's answer, or null when it says nothing (switched off, or not an answer). */
    @Nullable
    static String summary(String answer) {
        JsonObject o = JsonParser.parseString(answer).getAsJsonObject();
        if (!o.has("ok") || !o.get("ok").getAsBoolean() || o.has("off")) return null;
        return "number " + o.get("seq").getAsLong() + ", held by " + o.get("held").getAsString()
            + (o.has("behind") && o.get("behind").getAsBoolean() ? ", this computer is behind" : "")
            + ", " + o.get("computers").getAsInt() + " computer(s)";
    }
}

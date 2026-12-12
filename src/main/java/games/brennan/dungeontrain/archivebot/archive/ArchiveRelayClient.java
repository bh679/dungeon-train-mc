package games.brennan.dungeontrain.archivebot.archive;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.net.relay.RelayOutbox;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The relay copy of a player's archive record:
 *
 * <pre>
 * GET  &lt;relayBase&gt;/archive/me?uuid=&lt;no dashes&gt;   200 {"unlocks":[ids], "sorted":[bookKeys]}
 * POST &lt;relayBase&gt;/archive/unlock {"uuid","program","nonce"}        (through {@link RelayOutbox})
 * POST &lt;relayBase&gt;/archive/sort   {"uuid","bookKey","purpose","note"?,"nonce"}
 * </pre>
 *
 * <p>Fire-and-forget: own HTTP/1.1 client, every failure swallowed and logged at debug. A relay without
 * the routes means "nothing on the relay"; the local copy still holds everything.</p>
 */
public final class ArchiveRelayClient {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final String UNLOCK_PATH = "/archive/unlock";
    static final String SORT_PATH = "/archive/sort";

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(8))
            .build();
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    private ArchiveRelayClient() {}

    /** Fetch the relay record off-thread; {@code callback} runs on the HTTP thread for a well-formed answer. */
    public static void fetch(UUID player, Consumer<ArchiveRecord> callback) {
        try {
            String url = DungeonTrain.relayBaseUrl() + "/archive/me?uuid=" + noDashes(player);
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString()).whenComplete((resp, err) -> {
                try {
                    if (err != null || resp.statusCode() / 100 != 2) {
                        LOGGER.debug("[DungeonTrain] archive fetch skipped: {}", err != null ? err.toString() : resp.statusCode());
                        return;
                    }
                    ArchiveRecord parsed = parse(resp.body());
                    if (parsed != null) callback.accept(parsed);
                } catch (Throwable t) {
                    LOGGER.debug("[DungeonTrain] archive parse failed: {}", t.toString());
                }
            });
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] archive fetch failed to start: {}", t.toString());
        }
    }

    public static void postUnlock(UUID player, ArchiveProgram program) {
        try {
            JsonObject o = base(player);
            o.addProperty("program", program.id());
            RelayOutbox.get().enqueue(UNLOCK_PATH, o.toString(), player);
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] archive unlock not queued: {}", t.toString());
        }
    }

    public static void postSort(UUID player, String bookKey, ArchivePurpose purpose, String note) {
        try {
            RelayOutbox.get().enqueue(SORT_PATH, sortBody(player, bookKey, purpose, note), player);
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] archive sort not queued: {}", t.toString());
        }
    }

    static String sortBody(UUID player, String bookKey, ArchivePurpose purpose, String note) {
        JsonObject o = base(player);
        o.addProperty("bookKey", bookKey);
        o.addProperty("purpose", purpose.id());
        String words = purpose == ArchivePurpose.OTHER ? ArchiveNote.clean(note) : "";
        if (!words.isEmpty()) o.addProperty("note", words);
        return o.toString();
    }

    private static JsonObject base(UUID player) {
        JsonObject o = new JsonObject();
        o.addProperty("uuid", noDashes(player));
        o.addProperty("nonce", UUID.randomUUID().toString());
        return o;
    }

    /** The relay body as a record (purposes unknown, kept blank), or null when it is not well-formed. */
    static ArchiveRecord parse(String body) {
        JsonElement root = JsonParser.parseString(body);
        if (!root.isJsonObject()) return null;
        JsonObject o = root.getAsJsonObject();
        if (!o.has("unlocks") || !o.get("unlocks").isJsonArray()) return null;
        Set<String> unlocks = new LinkedHashSet<>();
        for (JsonElement e : o.getAsJsonArray("unlocks")) {
            if (e.isJsonPrimitive() && ArchiveProgram.byId(e.getAsString()).isPresent()) unlocks.add(e.getAsString());
        }
        Map<String, String> sorts = new HashMap<>();
        if (o.has("sorted") && o.get("sorted").isJsonArray()) {
            JsonArray sorted = o.getAsJsonArray("sorted");
            for (JsonElement e : sorted) {
                if (e.isJsonPrimitive() && ArchiveBookKey.isValid(e.getAsString())) sorts.put(e.getAsString(), "");
            }
        }
        return new ArchiveRecord(unlocks, sorts);
    }

    static String noDashes(UUID uuid) {
        return uuid.toString().replace("-", "");
    }
}

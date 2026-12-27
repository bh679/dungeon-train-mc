package games.brennan.dungeontrain.archivebot.archive;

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
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Up-votes for the books on My Reads, and titles for community books backfilled without one, from the
 * relay's {@code POST /books/lookup}. Answers are cached for everyone; each player asks at most once a
 * minute. A relay that is down or doesn't know the route (404 until it deploys) leaves votes blank.
 */
public final class ArchiveBookLookup {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final String PATH = "/books/lookup";
    static final int MAX_PER_CALL = 200;
    private static final long ASK_EVERY_MS = 60_000;

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(8))
            .build();
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    private static final Map<String, Integer> UP = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_ASK = new ConcurrentHashMap<>();

    /** A community book's title and author, as the relay has it. */
    public record Text(String key, String title, String author) {}

    private ArchiveBookLookup() {}

    /** Up-votes for a book, or -1 when unknown. */
    public static int upVotes(String bookType, String bookId) {
        if (bookType.isEmpty() || bookId.isEmpty()) return -1;
        return UP.getOrDefault(bookType + ":" + bookId, -1);
    }

    /**
     * Ask the relay about {@code reads} unless this player asked in the last minute. {@code onDone}
     * runs on the HTTP thread with any community-book titles learned, after the vote cache is filled.
     */
    public static void refresh(UUID player, List<ArchiveRead> reads, Consumer<List<Text>> onDone) {
        long now = System.currentTimeMillis();
        Long last = LAST_ASK.get(player);
        if (last != null && now - last < ASK_EVERY_MS) return;
        LAST_ASK.put(player, now);
        String body = body(reads);
        if (body == null) return;
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(DungeonTrain.relayBaseUrl() + PATH))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString()).whenComplete((resp, err) -> {
                try {
                    if (err != null || resp.statusCode() / 100 != 2) {
                        LOGGER.debug("[DungeonTrain] book lookup skipped: {}", err != null ? err.toString() : resp.statusCode());
                        return;
                    }
                    onDone.accept(apply(resp.body()));
                } catch (Throwable t) {
                    LOGGER.debug("[DungeonTrain] book lookup parse failed: {}", t.toString());
                }
            });
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] book lookup failed to start: {}", t.toString());
        }
    }

    public static void forget(UUID player) {
        LAST_ASK.remove(player);
    }

    /** The request body for the first {@link #MAX_PER_CALL} rows that have a vote identity, or null if none. */
    static String body(List<ArchiveRead> reads) {
        JsonArray books = new JsonArray();
        for (ArchiveRead r : reads) {
            if (r.bookType().isEmpty() || r.bookId().isEmpty()) continue;
            JsonObject b = new JsonObject();
            b.addProperty("type", r.bookType());
            b.addProperty("id", r.bookId());
            books.add(b);
            if (books.size() >= MAX_PER_CALL) break;
        }
        if (books.isEmpty()) return null;
        JsonObject root = new JsonObject();
        root.add("books", books);
        return root.toString();
    }

    /** Fill the vote cache from a relay answer; returns the community-book titles it carried. */
    static List<Text> apply(String json) {
        List<Text> texts = new ArrayList<>();
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonObject() || !root.getAsJsonObject().has("books")
            || !root.getAsJsonObject().get("books").isJsonArray()) return texts;
        for (JsonElement e : root.getAsJsonObject().getAsJsonArray("books")) {
            if (!e.isJsonObject()) continue;
            JsonObject o = e.getAsJsonObject();
            String type = str(o, "type");
            String id = str(o, "id");
            if (type.isEmpty() || id.isEmpty()) continue;
            if (o.has("up") && o.get("up").isJsonPrimitive()) {
                try {
                    UP.put(type + ":" + id, Math.max(0, o.get("up").getAsInt()));
                } catch (NumberFormatException ignored) {
                    // malformed count: leave unknown
                }
            }
            String title = str(o, "title");
            if ("shared".equals(type) && !title.isBlank() && id.length() <= 9 && id.chars().allMatch(Character::isDigit)) {
                texts.add(new Text(ArchiveBookKey.shared(Integer.parseInt(id)), title, str(o, "author")));
            }
        }
        return texts;
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }

    static void clearForTests() {
        UP.clear();
        LAST_ASK.clear();
    }
}

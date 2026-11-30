package games.brennan.dungeontrain.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * What this machine remembers about book replies, across every world and server, in
 * {@code config/dungeontrain-book-replies.json}:
 * <ul>
 *   <li>how many replies the player has signed to each chain (by its original's pool id), so the next
 *       one is numbered when the relay can't say;</li>
 *   <li>which reply letters they have already held, so the mailbox never offers one twice.</li>
 * </ul>
 * Kept apart from {@code ClientDisplayConfig}: these are records, not settings. No-throw.
 */
public final class BookReplyStore {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String FILE = "dungeontrain-book-replies.json";
    private static final int MAX_HELD = 10_000;

    private static Map<Integer, Integer> counts;
    private static Set<Integer> held;

    private BookReplyStore() {}

    public static synchronized int repliesTo(int rootId) {
        load();
        return counts.getOrDefault(rootId, 0);
    }

    public static synchronized void recordReply(int rootId) {
        if (rootId <= 0) return;
        load();
        counts.merge(rootId, 1, Integer::sum);
        save();
    }

    public static synchronized Set<Integer> heldMail() {
        load();
        return Set.copyOf(held);
    }

    public static synchronized void markHeld(int id) {
        if (id <= 0) return;
        load();
        if (held.size() >= MAX_HELD || !held.add(id)) return;
        save();
    }

    private static Path path() {
        return FMLPaths.CONFIGDIR.get().resolve(FILE);
    }

    private static void load() {
        if (counts != null) return;
        counts = new LinkedHashMap<>();
        held = new LinkedHashSet<>();
        try {
            Path p = path();
            if (!Files.exists(p)) return;
            JsonElement root = JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8));
            if (!root.isJsonObject()) return;
            JsonObject o = root.getAsJsonObject();
            if (o.has("replies") && o.get("replies").isJsonObject()) {
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("replies").entrySet()) {
                    int id = Integer.parseInt(e.getKey());
                    int n = e.getValue().getAsInt();
                    if (id > 0 && n > 0) counts.put(id, n);
                }
            }
            if (o.has("heldMail") && o.get("heldMail").isJsonArray()) {
                for (JsonElement e : o.getAsJsonArray("heldMail")) {
                    int id = e.getAsInt();
                    if (id > 0) held.add(id);
                }
            }
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] {} unreadable, starting fresh: {}", FILE, e.toString());
        }
    }

    private static void save() {
        try {
            JsonObject o = new JsonObject();
            JsonObject replies = new JsonObject();
            counts.forEach((k, v) -> replies.addProperty(Integer.toString(k), v));
            o.add("replies", replies);
            JsonArray arr = new JsonArray();
            held.forEach(arr::add);
            o.add("heldMail", arr);
            Files.writeString(path(), o.toString(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] could not save {}: {}", FILE, e.toString());
        }
    }
}

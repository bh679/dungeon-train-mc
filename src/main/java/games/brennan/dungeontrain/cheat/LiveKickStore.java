package games.brennan.dungeontrain.cheat;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * How often each player has been kicked from this Live server: {@value #FILE_NAME} in the server's own
 * folder, next to vanilla's {@code banned-players.json}. Outside the world, so a new world does not wipe
 * it, and written the moment it changes, so a crash does not either.
 *
 * <p>Server thread only.</p>
 */
public final class LiveKickStore {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public static final String FILE_NAME = "dungeontrain-live-kicks.json";
    /** What an unreadable file is moved to: the owner can still look at it. */
    static final String UNREADABLE_SUFFIX = ".unreadable";

    /** One player's record. */
    public record Entry(String name, int kicks) {}

    private final Path file;
    private Map<UUID, Entry> entries;

    private LiveKickStore(Path file, Map<UUID, Entry> entries) {
        this.file = file;
        this.entries = Map.copyOf(entries);
    }

    public static LiveKickStore load(Path folder) {
        Path file = folder.resolve(FILE_NAME);
        if (!Files.isRegularFile(file)) return new LiveKickStore(file, Map.of());
        try {
            return new LiveKickStore(file, parse(Files.readString(file, StandardCharsets.UTF_8)));
        } catch (IOException | RuntimeException e) {
            LOGGER.error("[DungeonTrain] {} can't be read, so kicks are counted from 0 again: {}", FILE_NAME, e.toString());
            setAside(file);
            return new LiveKickStore(file, Map.of());
        }
    }

    public int kicks(UUID player) {
        Entry entry = entries.get(player);
        return entry == null ? 0 : entry.kicks();
    }

    /** Count one more kick, and save. Returns the new count. */
    public int add(UUID player, String name) {
        int count = kicks(player) + 1;
        Map<UUID, Entry> next = new LinkedHashMap<>(entries);
        next.put(player, new Entry(name, count));
        replace(next);
        return count;
    }

    /** Forget a player's kicks, and save. False when they had none. */
    public boolean clear(UUID player) {
        if (!entries.containsKey(player)) return false;
        Map<UUID, Entry> next = new LinkedHashMap<>(entries);
        next.remove(player);
        replace(next);
        return true;
    }

    /** The player an owner means by a name (any case) or a full id. */
    public Optional<UUID> find(String nameOrId) {
        return entries.entrySet().stream()
            .filter(e -> e.getValue().name().equalsIgnoreCase(nameOrId) || e.getKey().toString().equalsIgnoreCase(nameOrId))
            .map(Map.Entry::getKey)
            .findFirst();
    }

    public Map<UUID, Entry> entries() {
        return entries;
    }

    private void replace(Map<UUID, Entry> next) {
        entries = Map.copyOf(next);
        try {
            Path temp = file.resolveSibling(FILE_NAME + ".tmp");
            Files.writeString(temp, GSON.toJson(toJson(entries)), StandardCharsets.UTF_8);
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            // Still counted until the server stops.
            LOGGER.error("[DungeonTrain] Could not save {}: {}", FILE_NAME, e.toString());
        }
    }

    private static JsonObject toJson(Map<UUID, Entry> entries) {
        JsonObject root = new JsonObject();
        entries.forEach((id, entry) -> {
            JsonObject o = new JsonObject();
            o.addProperty("name", entry.name());
            o.addProperty("kicks", entry.kicks());
            root.add(id.toString(), o);
        });
        return root;
    }

    private static Map<UUID, Entry> parse(String json) {
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonObject()) throw new JsonParseException("not a JSON object");
        Map<UUID, Entry> read = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : root.getAsJsonObject().entrySet()) {
            JsonObject o = e.getValue().getAsJsonObject();
            int kicks = o.get("kicks").getAsInt();
            if (kicks > 0) read.put(UUID.fromString(e.getKey()), new Entry(o.get("name").getAsString(), kicks));
        }
        return read;
    }

    private static void setAside(Path file) {
        try {
            Files.move(file, file.resolveSibling(FILE_NAME + UNREADABLE_SUFFIX), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] Could not set {} aside: {}", FILE_NAME, e.toString());
        }
    }
}

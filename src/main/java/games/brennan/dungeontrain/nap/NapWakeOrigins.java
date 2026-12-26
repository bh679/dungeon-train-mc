package games.brennan.dungeontrain.nap;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Which world each nap woke in, kept so a late answer about a nap can still reach its run:
 * {@code dungeontrain/naps/wake-origins.json}, {@code {napId: {owner, level, ts, moved}}}.
 *
 * <p>The relay can learn only after a nap woke that it had been handed to another computer (it woke here
 * from an old copy while offline; {@link NapWakeReports#answered}). That may be days later and in another
 * session, so the wake is noted here when it happens and marked {@code moved} when the answer comes;
 * {@link NapMovedWake} then makes that world's run Free Play and drops the entry.</p>
 *
 * <p>Only the newest {@value #KEEP} wakes are kept. A file that can't be read is treated as empty: the worst
 * outcome is a run that stays Ranked, which the relay has already flagged for an admin.</p>
 */
public final class NapWakeOrigins {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String FILE_NAME = "wake-origins.json";
    static final int KEEP = 40;
    private static final Object LOCK = new Object();
    /** Set when any entry may be marked moved, so the server tick only reads the file when there is news. */
    private static volatile boolean news = true;

    private final Path file;

    NapWakeOrigins(Path root) {
        this.file = root.resolve(NapStore.DIR).resolve(FILE_NAME);
    }

    public static NapWakeOrigins local() {
        return new NapWakeOrigins(PlayerDataPaths.root());
    }

    /** Nap {@code napId} just woke for {@code owner} in save folder {@code level}. Never throws. */
    void noteWoke(UUID napId, UUID owner, String level) {
        if (level == null || level.isEmpty()) return;
        update(root -> {
            JsonObject e = new JsonObject();
            e.addProperty("owner", owner.toString());
            e.addProperty("level", level);
            e.addProperty("ts", System.currentTimeMillis());
            e.addProperty("moved", false);
            root.add(napId.toString(), e);
        });
    }

    /** The relay says nap {@code napId} had moved to another computer before it woke here. Never throws. */
    void markMoved(UUID napId) {
        update(root -> {
            JsonElement e = root.get(napId.toString());
            if (e != null && e.isJsonObject()) e.getAsJsonObject().addProperty("moved", true);
        });
        news = true;
    }

    /** The naps marked moved that woke for {@code owner} in {@code level}. */
    List<UUID> movedIn(UUID owner, String level) {
        List<UUID> out = new ArrayList<>();
        synchronized (LOCK) {
            for (Map.Entry<String, JsonElement> e : read().entrySet()) {
                try {
                    JsonObject o = e.getValue().getAsJsonObject();
                    if (o.get("moved").getAsBoolean() && owner.toString().equals(o.get("owner").getAsString())
                        && level.equals(o.get("level").getAsString())) out.add(UUID.fromString(e.getKey()));
                } catch (RuntimeException ignored) {
                    // not an entry
                }
            }
        }
        return out;
    }

    /** The run nap {@code napId} woke into has been dealt with. */
    void settle(UUID napId) {
        update(root -> root.remove(napId.toString()));
    }

    /** True once since the last answer that marked a nap moved (and once per launch). */
    static boolean takeNews() {
        boolean had = news;
        news = false;
        return had;
    }

    private void update(java.util.function.Consumer<JsonObject> change) {
        synchronized (LOCK) {
            try {
                JsonObject root = read();
                change.accept(root);
                trim(root);
                Files.createDirectories(file.getParent());
                Path tmp = file.resolveSibling(FILE_NAME + ".tmp");
                Files.writeString(tmp, root.toString(), StandardCharsets.UTF_8);
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException | RuntimeException e) {
                LOGGER.warn("[DungeonTrain] Nap wake origins could not be written: {}", e.toString());
            }
        }
    }

    private static void trim(JsonObject root) {
        if (root.size() <= KEEP) return;
        List<Map.Entry<String, JsonElement>> oldestFirst = new ArrayList<>(root.entrySet());
        oldestFirst.sort(Comparator.comparingLong(NapWakeOrigins::ts));
        for (Map.Entry<String, JsonElement> e : oldestFirst.subList(0, oldestFirst.size() - KEEP)) root.remove(e.getKey());
    }

    private static long ts(Map.Entry<String, JsonElement> e) {
        try {
            return e.getValue().getAsJsonObject().get("ts").getAsLong();
        } catch (RuntimeException ex) {
            return 0L;
        }
    }

    private JsonObject read() {
        try {
            if (!Files.isRegularFile(file)) return new JsonObject();
            JsonElement root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            return root.isJsonObject() ? root.getAsJsonObject() : new JsonObject();
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Nap wake origins unreadable, starting empty: {}", e.toString());
            return new JsonObject();
        }
    }
}

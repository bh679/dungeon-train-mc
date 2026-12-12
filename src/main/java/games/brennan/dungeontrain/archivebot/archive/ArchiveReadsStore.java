package games.brennan.dungeontrain.archivebot.archive;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;

/**
 * Each player's reading history for My Reads, kept across every world and life at
 * {@code <gameDir>/dungeontrain/stats/<uuid>.reads.json}. Grow-only up to {@link ArchiveReads#CAP} rows.
 * Same shape as {@link ArchiveStore}: a cache, one writer thread, atomic writes.
 */
public final class ArchiveReadsStore {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long FLUSH_TIMEOUT_SECONDS = 10;

    private static final Map<UUID, ArchiveReads> CACHE = new ConcurrentHashMap<>();
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "DungeonTrain-ArchiveReads");
        thread.setDaemon(true);
        return thread;
    });
    private static volatile Function<UUID, Path> resolver = ArchiveReadsStore::file;

    private ArchiveReadsStore() {}

    public static Path file(UUID playerUuid) {
        return PlayerDataPaths.dir(PlayerDataPaths.STATS).resolve(playerUuid + ".reads.json");
    }

    public static synchronized ArchiveReads read(UUID playerUuid) {
        return CACHE.computeIfAbsent(playerUuid, uuid -> readFile(resolver.apply(uuid)));
    }

    /** Replace the list with {@code next} merged over what is stored, and write it when it changed. */
    public static synchronized ArchiveReads save(UUID playerUuid, ArchiveReads next) {
        ArchiveReads before = read(playerUuid);
        ArchiveReads merged = next.union(before);
        if (!merged.equals(before)) {
            CACHE.put(playerUuid, merged);
            Path path = resolver.apply(playerUuid);
            WRITER.execute(() -> writeAtomic(path, merged));
        }
        return merged;
    }

    public static void evict(UUID playerUuid) {
        CACHE.remove(playerUuid);
    }

    public static void flush() {
        try {
            WRITER.submit(() -> {}).get(FLUSH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException e) {
            LOGGER.warn("[DungeonTrain] ArchiveReadsStore: flush did not finish: {}", e.toString());
        }
    }

    static ArchiveReads readFile(Path path) {
        if (!Files.isRegularFile(path)) return ArchiveReads.EMPTY;
        try (Reader reader = Files.newBufferedReader(path)) {
            return decode(JsonParser.parseReader(reader));
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] ArchiveReadsStore: couldn't read {}: {}", path, e.toString());
            return ArchiveReads.EMPTY;
        }
    }

    static ArchiveReads decode(JsonElement root) {
        if (!root.isJsonObject() || !root.getAsJsonObject().has("reads")
            || !root.getAsJsonObject().get("reads").isJsonArray()) return ArchiveReads.EMPTY;
        List<ArchiveRead> rows = new ArrayList<>();
        for (JsonElement e : root.getAsJsonObject().getAsJsonArray("reads")) {
            if (!e.isJsonObject()) continue;
            JsonObject o = e.getAsJsonObject();
            String key = str(o, "key");
            if (!ArchiveBookKey.isValid(key)) continue;
            ArchiveRead.Rebuild rebuild = ArchiveRead.Rebuild.NONE;
            if (o.has("rebuild") && o.get("rebuild").isJsonObject()) {
                JsonObject r = o.getAsJsonObject("rebuild");
                try {
                    rebuild = new ArchiveRead.Rebuild(ArchiveRead.Rebuild.Kind.valueOf(str(r, "kind")),
                        str(r, "name"), num(r, "index"), num(r, "variant"));
                } catch (IllegalArgumentException ignored) {
                    rebuild = ArchiveRead.Rebuild.NONE;
                }
            }
            rows.add(new ArchiveRead(key, str(o, "type"), str(o, "id"), str(o, "title"), str(o, "author"),
                rebuild, o.has("at") && o.get("at").isJsonPrimitive() ? o.get("at").getAsLong() : 0L));
        }
        return ArchiveReads.EMPTY.union(new ArchiveReads(rows));
    }

    static JsonObject encode(ArchiveReads reads) {
        JsonArray rows = new JsonArray();
        for (ArchiveRead r : reads.rows()) {
            JsonObject o = new JsonObject();
            o.addProperty("key", r.key());
            if (!r.bookType().isEmpty()) o.addProperty("type", r.bookType());
            if (!r.bookId().isEmpty()) o.addProperty("id", r.bookId());
            o.addProperty("title", r.title());
            o.addProperty("author", r.author());
            if (r.printable()) {
                JsonObject b = new JsonObject();
                b.addProperty("kind", r.rebuild().kind().name());
                b.addProperty("name", r.rebuild().name());
                b.addProperty("index", r.rebuild().index());
                b.addProperty("variant", r.rebuild().variant());
                o.add("rebuild", b);
            }
            o.addProperty("at", r.firstRead());
            rows.add(o);
        }
        JsonObject root = new JsonObject();
        root.add("reads", rows);
        return root;
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }

    private static int num(JsonObject o, String k) {
        try {
            return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsInt() : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static void writeAtomic(Path path, ArchiveReads reads) {
        Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
        try {
            Files.createDirectories(path.getParent());
            try (Writer writer = Files.newBufferedWriter(tmp)) {
                writer.write(encode(reads).toString());
            }
            try {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] ArchiveReadsStore: write {} failed: {}", path, e.getMessage());
        }
    }

    // ---------------- Tests ----------------

    static void useDirectoryForTests(Path dir) {
        flush();
        CACHE.clear();
        resolver = uuid -> dir.resolve(uuid + ".reads.json");
    }

    static void resetForTests() {
        flush();
        CACHE.clear();
        resolver = ArchiveReadsStore::file;
    }
}

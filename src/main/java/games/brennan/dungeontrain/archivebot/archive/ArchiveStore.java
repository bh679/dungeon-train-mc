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
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;

/**
 * Each player's archive record, kept across every world and life at
 * {@code <gameDir>/dungeontrain/stats/<uuid>.archive.json}. Grow-only: a program once unlocked and a
 * book once sorted are never forgotten, except that an advancement reset uninstalls every program
 * ({@link ArchiveRecord#withProgramsCleared}). The relay holds a second copy ({@link ArchiveRelayClient}),
 * merged in at login, so a new computer or a wiped folder gets everything back.
 */
public final class ArchiveStore {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long FLUSH_TIMEOUT_SECONDS = 10;

    private static final Map<UUID, ArchiveRecord> CACHE = new ConcurrentHashMap<>();
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "DungeonTrain-Archive");
        thread.setDaemon(true);
        return thread;
    });
    private static volatile Function<UUID, Path> resolver = ArchiveStore::file;

    private ArchiveStore() {}

    public static Path file(UUID playerUuid) {
        return PlayerDataPaths.dir(PlayerDataPaths.STATS).resolve(playerUuid + ".archive.json");
    }

    public static synchronized ArchiveRecord read(UUID playerUuid) {
        return CACHE.computeIfAbsent(playerUuid, uuid -> readFile(resolver.apply(uuid)));
    }

    /** Replace the record with {@code next} (always a superset, or a newer reset) and write it when it changed. */
    public static synchronized ArchiveRecord save(UUID playerUuid, ArchiveRecord next) {
        ArchiveRecord merged = next.union(read(playerUuid));
        if (!merged.equals(read(playerUuid))) {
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
            LOGGER.warn("[DungeonTrain] ArchiveStore: flush did not finish: {}", e.toString());
        }
    }

    static ArchiveRecord readFile(Path path) {
        if (!Files.isRegularFile(path)) return ArchiveRecord.EMPTY;
        try (Reader reader = Files.newBufferedReader(path)) {
            return decode(JsonParser.parseReader(reader));
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] ArchiveStore: couldn't read {}: {}", path, e.toString());
            return ArchiveRecord.EMPTY;
        }
    }

    static ArchiveRecord decode(JsonElement root) {
        if (!root.isJsonObject()) return ArchiveRecord.EMPTY;
        JsonObject o = root.getAsJsonObject();
        Set<String> unlocks = new LinkedHashSet<>();
        if (o.has("unlocks") && o.get("unlocks").isJsonArray()) {
            for (JsonElement e : o.getAsJsonArray("unlocks")) if (e.isJsonPrimitive()) unlocks.add(e.getAsString());
        }
        Map<String, String> sorts = new HashMap<>();
        if (o.has("sorts") && o.get("sorts").isJsonObject()) {
            for (var e : o.getAsJsonObject("sorts").entrySet()) {
                if (ArchiveBookKey.isValid(e.getKey()) && e.getValue().isJsonPrimitive()) {
                    sorts.put(e.getKey(), e.getValue().getAsString());
                }
            }
        }
        Map<String, String> notes = new HashMap<>();
        if (o.has("notes") && o.get("notes").isJsonObject()) {
            for (var e : o.getAsJsonObject("notes").entrySet()) {
                if (e.getValue().isJsonPrimitive()) notes.put(e.getKey(), ArchiveNote.clean(e.getValue().getAsString()));
            }
        }
        ArchivePrintRequest request = ArchivePrintRequest.NONE;
        if (o.has("request") && o.get("request").isJsonObject()) {
            JsonObject r = o.getAsJsonObject("request");
            String item = r.has("item") && r.get("item").isJsonPrimitive() ? r.get("item").getAsString() : "";
            request = new ArchivePrintRequest(item, count(r, "amount"), count(r, "have"));
        }
        return new ArchiveRecord(unlocks, sorts, notes, request, count(o, "earned"), count(o, "printed"),
            decodeReset(o), count(o, "wipes"));
    }

    /** The perk reset's progress; a slot this version doesn't know is left out, so a new one is rolled for it. */
    private static ArchiveResetPrice decodeReset(JsonObject o) {
        if (!o.has("reset") || !o.get("reset").isJsonObject()) return ArchiveResetPrice.NONE;
        JsonObject r = o.getAsJsonObject("reset");
        List<ArchiveResetPrice.Slot> slots = new ArrayList<>();
        if (r.has("slots") && r.get("slots").isJsonArray()) {
            for (JsonElement e : r.getAsJsonArray("slots")) {
                if (!e.isJsonObject()) continue;
                JsonObject s = e.getAsJsonObject();
                if (!s.has("item") || !s.get("item").isJsonPrimitive()) continue;
                ArchiveResetItem.byId(s.get("item").getAsString()).ifPresent(item ->
                    slots.add(new ArchiveResetPrice.Slot(item, count(s, "amount"), count(s, "have"))));
            }
        }
        boolean booked = r.has("booked") && r.get("booked").isJsonPrimitive() && r.get("booked").getAsBoolean();
        return new ArchiveResetPrice(count(r, "resets"), count(r, "apples"), slots, booked, count(r, "bookedFor"),
            reversals(r));
    }

    private static List<String> reversals(JsonObject reset) {
        List<String> out = new ArrayList<>();
        if (!reset.has("reversals") || !reset.get("reversals").isJsonArray()) return out;
        for (JsonElement e : reset.getAsJsonArray("reversals")) if (e.isJsonPrimitive()) out.add(e.getAsString());
        return out;
    }

    private static JsonObject encodeReset(ArchiveResetPrice reset) {
        JsonObject r = new JsonObject();
        r.addProperty("resets", reset.resets());
        r.addProperty("apples", reset.apples());
        if (reset.booked()) r.addProperty("booked", true);
        if (reset.bookedFor() > 0) r.addProperty("bookedFor", reset.bookedFor());
        JsonArray slots = new JsonArray();
        for (ArchiveResetPrice.Slot slot : reset.slots()) {
            JsonObject s = new JsonObject();
            s.addProperty("item", slot.item().id());
            s.addProperty("amount", slot.amount());
            s.addProperty("have", slot.have());
            slots.add(s);
        }
        r.add("slots", slots);
        if (!reset.reversals().isEmpty()) {
            JsonArray reversals = new JsonArray();
            reset.reversals().forEach(reversals::add);
            r.add("reversals", reversals);
        }
        return r;
    }

    private static int count(JsonObject o, String key) {
        try {
            return o.has(key) && o.get(key).isJsonPrimitive() ? Math.max(0, o.get(key).getAsInt()) : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static JsonObject encode(ArchiveRecord record) {
        JsonObject o = new JsonObject();
        JsonArray unlocks = new JsonArray();
        record.unlocks().stream().sorted().forEach(unlocks::add);
        o.add("unlocks", unlocks);
        JsonObject sorts = new JsonObject();
        record.sorts().entrySet().stream().sorted(Map.Entry.comparingByKey())
            .forEach(e -> sorts.addProperty(e.getKey(), e.getValue()));
        o.add("sorts", sorts);
        if (!record.notes().isEmpty()) {
            JsonObject notes = new JsonObject();
            record.notes().entrySet().stream().sorted(Map.Entry.comparingByKey())
                .forEach(e -> notes.addProperty(e.getKey(), e.getValue()));
            o.add("notes", notes);
        }
        if (!record.request().item().isEmpty()) {
            JsonObject r = new JsonObject();
            r.addProperty("item", record.request().item());
            r.addProperty("amount", record.request().amount());
            r.addProperty("have", record.request().have());
            o.add("request", r);
        }
        if (record.earned() > 0) o.addProperty("earned", record.earned());
        if (record.printed() > 0) o.addProperty("printed", record.printed());
        if (record.wipes() > 0) o.addProperty("wipes", record.wipes());
        if (!record.reset().equals(ArchiveResetPrice.NONE)) o.add("reset", encodeReset(record.reset()));
        return o;
    }

    static void writeAtomic(Path path, ArchiveRecord record) {
        Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
        try {
            Files.createDirectories(path.getParent());
            try (Writer writer = Files.newBufferedWriter(tmp)) {
                writer.write(encode(record).toString());
            }
            try {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] ArchiveStore: write {} failed: {}", path, e.getMessage());
        }
    }

    // ---------------- Tests ----------------

    static void useDirectoryForTests(Path dir) {
        flush();
        CACHE.clear();
        resolver = uuid -> dir.resolve(uuid + ".archive.json");
    }

    static void resetForTests() {
        flush();
        CACHE.clear();
        resolver = ArchiveStore::file;
    }
}

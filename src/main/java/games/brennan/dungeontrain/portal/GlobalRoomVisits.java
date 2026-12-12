package games.brennan.dungeontrain.portal;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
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
 * One player's dimensional sub-variant visits ({@link PortalRoomVisits}), kept across worlds. Dungeon
 * Train starts a new world every run, and the per-world attachment alone would start each run at
 * zero: the first step of an ordered group (the CMRA reception) would come first every run. Lives at
 * {@code <gameDir>/dungeontrain/stats/<uuid>.room-visits.json}.
 *
 * <p>The world's attachment stays the working copy; this file mirrors it. On login the two merge
 * (the larger count per room), and every visit is pushed back here. Merging only grows a count, so
 * it is safe to apply in any order. The same shape as
 * {@link games.brennan.dungeontrain.compat.photo.GlobalPhotoProgress}: writes happen on one
 * background thread, so a visit never waits on the disk.</p>
 */
public final class GlobalRoomVisits {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long FLUSH_TIMEOUT_SECONDS = 10;
    private static final Codec<Map<String, Integer>> CODEC = Codec.unboundedMap(Codec.STRING, Codec.INT);

    private static final Map<UUID, Map<String, Integer>> CACHE = new ConcurrentHashMap<>();
    private static final Map<UUID, Map<String, Integer>> PENDING = new ConcurrentHashMap<>();
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "DungeonTrain-RoomVisits");
        thread.setDaemon(true);
        return thread;
    });
    private static volatile Function<UUID, Path> resolver = GlobalRoomVisits::file;

    private GlobalRoomVisits() {}

    public static Path file(UUID playerUuid) {
        return PlayerDataPaths.dir(PlayerDataPaths.STATS).resolve(playerUuid + ".room-visits.json");
    }

    /** The larger count of each room from both — a new map, neither input is changed. */
    public static Map<String, Integer> mergeCounts(Map<String, Integer> a, Map<String, Integer> b) {
        Map<String, Integer> out = new HashMap<>(a);
        b.forEach((room, n) -> out.merge(room, n, Math::max));
        return Map.copyOf(out);
    }

    /** The player's banked visits (empty when none). */
    public static synchronized Map<String, Integer> read(UUID playerUuid) {
        return cached(playerUuid);
    }

    /**
     * Merge {@code counts} into the banked visits and queue the write when anything grew.
     *
     * @return the merged visits
     */
    public static synchronized Map<String, Integer> merge(UUID playerUuid, Map<String, Integer> counts) {
        Map<String, Integer> current = cached(playerUuid);
        Map<String, Integer> merged = mergeCounts(current, counts);
        if (!merged.equals(current)) {
            CACHE.put(playerUuid, merged);
            PENDING.put(playerUuid, merged);
            WRITER.execute(() -> writePending(playerUuid));
        }
        return merged;
    }

    /** Forget the player's banked visits (debug reset). */
    public static synchronized boolean deleteFor(UUID playerUuid) throws IOException {
        flush();
        CACHE.remove(playerUuid);
        PENDING.remove(playerUuid);
        return Files.deleteIfExists(resolver.apply(playerUuid));
    }

    public static void evict(UUID playerUuid) {
        CACHE.remove(playerUuid);
    }

    public static void flushAndClearAll() {
        flush();
        CACHE.clear();
    }

    public static void flush() {
        try {
            WRITER.submit(() -> {}).get(FLUSH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            LOGGER.warn("[DungeonTrain] GlobalRoomVisits: flush interrupted");
        } catch (ExecutionException | TimeoutException e) {
            LOGGER.warn("[DungeonTrain] GlobalRoomVisits: flush did not finish: {}", e.toString());
        }
    }

    private static Map<String, Integer> cached(UUID playerUuid) {
        return CACHE.computeIfAbsent(playerUuid, uuid -> {
            Map<String, Integer> pending = PENDING.get(uuid);
            return pending != null ? pending : readFile(resolver.apply(uuid));
        });
    }

    private static void writePending(UUID playerUuid) {
        Map<String, Integer> snapshot = PENDING.get(playerUuid);
        if (snapshot == null) return;
        try {
            writeAtomic(resolver.apply(playerUuid), snapshot);
        } catch (RuntimeException e) {
            LOGGER.error("[DungeonTrain] GlobalRoomVisits: background write for {} failed", playerUuid, e);
        }
        PENDING.remove(playerUuid, snapshot);
    }

    static Map<String, Integer> readFile(Path path) {
        if (!Files.isRegularFile(path)) return Map.of();
        try (Reader reader = Files.newBufferedReader(path)) {
            JsonElement element = JsonParser.parseReader(reader);
            var result = CODEC.parse(JsonOps.INSTANCE, element);
            if (result.error().isPresent()) {
                LOGGER.warn("[DungeonTrain] GlobalRoomVisits: failed to parse {}: {}",
                    path, result.error().get().message());
                return Map.of();
            }
            return Map.copyOf(result.result().orElse(Map.of()));
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] GlobalRoomVisits: couldn't read {}: {}", path, e.toString());
            return Map.of();
        }
    }

    static void writeAtomic(Path path, Map<String, Integer> counts) {
        var result = CODEC.encodeStart(JsonOps.INSTANCE, counts);
        if (result.error().isPresent()) {
            LOGGER.error("[DungeonTrain] GlobalRoomVisits: encode failed: {}", result.error().get().message());
            return;
        }
        Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
        try {
            Files.createDirectories(path.getParent());
            try (Writer writer = Files.newBufferedWriter(tmp)) {
                writer.write(result.result().orElseThrow().toString());
            }
            try {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] GlobalRoomVisits: write {} failed: {}", path, e.getMessage());
        }
    }

    // ---------------- Tests ----------------

    static void useDirectoryForTests(Path dir) {
        flushAndClearAll();
        resolver = uuid -> dir.resolve(uuid + ".room-visits.json");
    }

    static void resetForTests() {
        flushAndClearAll();
        resolver = GlobalRoomVisits::file;
    }
}

package games.brennan.dungeontrain.provenance;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The relay's registry of hacked items ({@code GET /hacked-items/registry}): fingerprint to item id, plus
 * the ids and fingerprints an admin cleared. Held in memory, cached on disk so it works with the relay
 * down, refreshed off-thread. Every read is a lock-free look at an immutable snapshot. No-throw.
 */
public final class HackedRegistry {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String FILE_NAME = "dungeontrain-hacked-items.json";
    private static final Pattern HEX = Pattern.compile("^[0-9a-f]{32}$");
    private static final int MAX_ENTRIES = 50_000;

    private static final HttpClient HTTP = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(8))
        .build();

    /** One immutable view of the registry. */
    record Snapshot(Map<String, String> items, Set<String> clearedFps, Set<String> clearedIds) {
        static final Snapshot EMPTY = new Snapshot(Map.of(), Set.of(), Set.of());
    }

    private static volatile Snapshot current = Snapshot.EMPTY;
    private static volatile boolean diskLoaded;
    private static volatile boolean fetching;

    private HackedRegistry() {}

    /** The id the registry holds for fingerprint {@code fp}, unless it was cleared. */
    public static Optional<String> idFor(String fp) {
        Snapshot s = snapshot();
        if (s.clearedFps().contains(fp)) return Optional.empty();
        return Optional.ofNullable(s.items().get(fp));
    }

    /** Whether an admin cleared this id or fingerprint. */
    public static boolean cleared(String id, String fp) {
        Snapshot s = snapshot();
        return (id != null && s.clearedIds().contains(id)) || (fp != null && s.clearedFps().contains(fp));
    }

    public static int size() {
        return snapshot().items().size();
    }

    static Snapshot snapshot() {
        loadDiskOnce();
        return current;
    }

    /** Fetch the registry from the relay off the server thread; a failure keeps what is cached. */
    public static void refreshAsync() {
        if (fetching || !games.brennan.dungeontrain.config.DungeonTrainConfig.isWorldInfoToRelay()) return;
        fetching = true;
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(DungeonTrain.relayBaseUrl() + "/hacked-items/registry"))
                .timeout(Duration.ofSeconds(15))
                .header("Accept", "application/json")
                .GET()
                .build();
            HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString()).whenComplete((resp, err) -> {
                try {
                    if (err != null || resp.statusCode() / 100 != 2) {
                        LOGGER.debug("[DungeonTrain] hacked registry fetch failed: {}",
                            err != null ? err.toString() : "HTTP " + resp.statusCode());
                        return;
                    }
                    Optional<Snapshot> parsed = parse(resp.body());
                    if (parsed.isEmpty()) return;
                    accept(parsed.get());
                    saveDisk(resp.body());
                    LOGGER.info("[DungeonTrain] hacked registry: {} item(s), {} cleared",
                        parsed.get().items().size(), parsed.get().clearedIds().size() + parsed.get().clearedFps().size());
                } catch (Throwable t) {
                    LOGGER.debug("[DungeonTrain] hacked registry parse failed: {}", t.toString());
                } finally {
                    fetching = false;
                }
            });
        } catch (Throwable t) {
            fetching = false;
            LOGGER.debug("[DungeonTrain] hacked registry request failed to start: {}", t.toString());
        }
    }

    /** Swap in {@code s}, also from a fetch or a test. */
    static void accept(Snapshot s) {
        diskLoaded = true;
        current = s;
    }

    /**
     * {@code {"ok":true,"items":{fp:id},"cleared":{"fps":[...],"ids":[...]}}}; anything malformed is empty.
     * Entries that are not 32 lower-case hex characters are dropped.
     */
    static Optional<Snapshot> parse(String body) {
        try {
            JsonElement root = JsonParser.parseString(body);
            if (!root.isJsonObject()) return Optional.empty();
            JsonObject o = root.getAsJsonObject();
            if (!o.has("items") || !o.get("items").isJsonObject()) return Optional.empty();
            Map<String, String> items = new HashMap<>();
            for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("items").entrySet()) {
                if (items.size() >= MAX_ENTRIES) break;
                if (!HEX.matcher(e.getKey()).matches() || !e.getValue().isJsonPrimitive()) continue;
                String id = e.getValue().getAsString();
                if (HEX.matcher(id).matches()) items.put(e.getKey(), id);
            }
            Set<String> fps = new HashSet<>();
            Set<String> ids = new HashSet<>();
            if (o.has("cleared") && o.get("cleared").isJsonObject()) {
                JsonObject c = o.getAsJsonObject("cleared");
                readHex(c, "fps", fps);
                readHex(c, "ids", ids);
            }
            return Optional.of(new Snapshot(Map.copyOf(items), Set.copyOf(fps), Set.copyOf(ids)));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    private static void readHex(JsonObject o, String key, Set<String> out) {
        if (!o.has(key) || !o.get(key).isJsonArray()) return;
        JsonArray arr = o.getAsJsonArray(key);
        for (JsonElement e : arr) {
            if (out.size() >= MAX_ENTRIES) return;
            if (e.isJsonPrimitive() && HEX.matcher(e.getAsString()).matches()) out.add(e.getAsString());
        }
    }

    private static synchronized void loadDiskOnce() {
        if (diskLoaded) return;
        diskLoaded = true;
        Path file = file();
        if (file == null || !Files.exists(file)) return;
        try {
            parse(Files.readString(file, StandardCharsets.UTF_8)).ifPresent(s -> current = s);
        } catch (Exception e) {
            LOGGER.debug("[DungeonTrain] hacked registry: could not read {}: {}", file, e.toString());
        }
    }

    private static void saveDisk(String body) {
        Path target = file();
        if (target == null) return;
        try {
            if (target.getParent() != null) Files.createDirectories(target.getParent());
            Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
            Files.writeString(tmp, body, StandardCharsets.UTF_8);
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            LOGGER.debug("[DungeonTrain] hacked registry: failed to write {}: {}", target, e.toString());
        }
    }

    private static Path file() {
        try {
            return FMLPaths.CONFIGDIR.get().resolve(FILE_NAME);
        } catch (Throwable t) {
            return null;
        }
    }
}

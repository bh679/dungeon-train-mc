package games.brennan.dungeontrain.editor;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.template.StagePalette;
import games.brennan.dungeontrain.template.TrackStage;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * The baked palette of each {@link TrackStage} — what the Track Stage placeholder blocks
 * ({@code trackstage_*}) become in that band. Same tiers as {@link StageStore}: the bundled
 * {@code data/dungeontrain/track_stages.json}, the per-install override
 * ({@code <config>/dungeontrain/track_stages.json}, entries that differ from bundled), and in editor
 * dev mode the whole map promoted back to the source tree so it ships.
 *
 * <pre>{ "default": { "solid": [...], ... }, "nether": { ... }, "deeper_dark": { ... } }</pre>
 * Each value is a {@link StagePalette} object. A band with no palette resolves through
 * {@link StagePalette#DEFAULT}.
 */
public final class TrackStageStore {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String CONFIG_FILE = "track_stages.json";
    static final String BUNDLED_RESOURCE = "/data/dungeontrain/track_stages.json";
    static final String SOURCE_RELATIVE_PATH = "src/main/resources/data/dungeontrain/track_stages.json";

    private static volatile Map<TrackStage, StagePalette> current;
    private static volatile Map<TrackStage, StagePalette> bundled = Collections.emptyMap();

    private TrackStageStore() {}

    /** The baked palette of {@code stage}, if any. */
    public static Optional<StagePalette> get(TrackStage stage) {
        return Optional.ofNullable(snapshot().get(stage));
    }

    /** What {@code stage}'s Track Stage blocks read: its palette, else {@link StagePalette#DEFAULT}. */
    public static StagePalette paletteOf(TrackStage stage) {
        return get(stage).orElse(StagePalette.DEFAULT);
    }

    private static Map<TrackStage, StagePalette> snapshot() {
        Map<TrackStage, StagePalette> map = current;
        if (map == null) {
            synchronized (TrackStageStore.class) {
                if (current == null) reload();
                map = current;
            }
        }
        return map;
    }

    /** Re-read bundled + config (the template reload barrier calls this). */
    public static synchronized void reload() {
        EnumMap<TrackStage, StagePalette> bundledMap = new EnumMap<>(TrackStage.class);
        parseInto(bundledMap, openBundled(), BUNDLED_RESOURCE);
        EnumMap<TrackStage, StagePalette> loaded = new EnumMap<>(bundledMap);
        Path file = configPath();
        if (Files.isRegularFile(file)) {
            try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                parseInto(loaded, r, file.toString());
            } catch (Exception e) {
                LOGGER.error("[DungeonTrain] Failed to read track stages from {}: {}", file, e.toString());
            }
        }
        bundled = Collections.unmodifiableMap(bundledMap);
        current = Collections.unmodifiableMap(loaded);
        LOGGER.info("[DungeonTrain] Track stages loaded — {} palette(s) ({} bundled).", loaded.size(), bundledMap.size());
    }

    /** Persist {@code palette} for {@code stage}: config delta, then (dev mode) the source tree. */
    public static synchronized void save(TrackStage stage, StagePalette palette) throws IOException {
        EnumMap<TrackStage, StagePalette> next = new EnumMap<>(TrackStage.class);
        next.putAll(snapshot());
        if (palette == null) next.remove(stage); else next.put(stage, palette);
        current = Collections.unmodifiableMap(next);
        EnumMap<TrackStage, StagePalette> delta = new EnumMap<>(TrackStage.class);
        for (Map.Entry<TrackStage, StagePalette> e : next.entrySet()) {
            if (!e.getValue().equals(bundled.get(e.getKey()))) delta.put(e.getKey(), e.getValue());
        }
        writeJson(configPath(), delta);
        trySaveToSource(next);
    }

    private static void parseInto(Map<TrackStage, StagePalette> into, Reader reader, String label) {
        if (reader == null) return;
        try (Reader r = reader) {
            JsonElement root = JsonParser.parseReader(r);
            if (root == null || !root.isJsonObject()) {
                LOGGER.warn("[DungeonTrain] {} is not a JSON object — ignoring.", label);
                return;
            }
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject().entrySet()) {
                Optional<TrackStage> stage = TrackStage.byId(e.getKey());
                StagePalette palette = StagePalette.fromJson(e.getValue());
                if (stage.isEmpty() || palette == null) {
                    LOGGER.warn("[DungeonTrain] {}: ignoring unknown track stage '{}'.", label, e.getKey());
                    continue;
                }
                into.put(stage.get(), palette);
            }
        } catch (Exception e) {
            LOGGER.error("[DungeonTrain] Failed to parse track stages from {}: {}", label, e.toString());
        }
    }

    private static Reader openBundled() {
        InputStream in = TrackStageStore.class.getResourceAsStream(BUNDLED_RESOURCE);
        return in == null ? null : new InputStreamReader(in, StandardCharsets.UTF_8);
    }

    private static void writeJson(Path file, Map<TrackStage, StagePalette> palettes) throws IOException {
        Files.createDirectories(file.getParent());
        JsonObject out = new JsonObject();
        for (Map.Entry<String, StagePalette> e : byId(palettes).entrySet()) {
            out.add(e.getKey(), e.getValue().toJson());
        }
        try (Writer w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            new GsonBuilder().setPrettyPrinting().create().toJson(out, w);
        }
    }

    private static Map<String, StagePalette> byId(Map<TrackStage, StagePalette> palettes) {
        TreeMap<String, StagePalette> out = new TreeMap<>();
        for (Map.Entry<TrackStage, StagePalette> e : palettes.entrySet()) out.put(e.getKey().id(), e.getValue());
        return out;
    }

    /** {@code <config>/dungeontrain/track_stages.json}, beside {@code stages.json}. */
    public static Path configPath() {
        return UserContentPaths.legacyRoot().resolve(CONFIG_FILE);
    }

    private static void trySaveToSource(Map<TrackStage, StagePalette> palettes) {
        if (!EditorDevMode.isEnabled()) return;
        Path gameDir = FMLPaths.GAMEDIR.get();
        Path root = gameDir == null ? null : gameDir.getParent();
        if (root == null) return;
        Path resources = root.resolve("src/main/resources");
        if (!Files.isDirectory(resources) || !Files.isWritable(resources)) return;
        try {
            writeJson(root.resolve(SOURCE_RELATIVE_PATH), palettes);
            LOGGER.info("[DungeonTrain] Wrote bundled track stages to source tree (devmode promote).");
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Failed to write bundled track stages to source tree: {}", e.toString());
        }
    }
}

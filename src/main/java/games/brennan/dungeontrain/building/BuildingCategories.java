package games.brennan.dungeontrain.building;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.editor.UserContentPaths;
import games.brennan.dungeontrain.worldgen.TrainPhase;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The live {@link BuildingCategorySettings} and which category each building sits in.
 *
 * <p>The settings live in {@value #FILE} in the buildings folder: the player's package first, then the
 * jar's ({@code data/dungeontrain/structure/buildings/}), then {@link BuildingCategorySettings#defaults()}.
 * A change writes the player's file and, in a dev checkout, the source copy so it ships with the next build
 * — the same split {@link BuildingMeta} uses.</p>
 *
 * <p>Worldgen reads this on its worker threads, so both the settings and the building-to-category map are
 * immutable snapshots swapped whole. {@link #version()} moves on every change; anything that memoises a
 * verdict made from these settings keys on it.</p>
 */
public final class BuildingCategories {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The settings file, beside the buildings it describes. */
    public static final String FILE = "_categories.json";
    private static final String RESOURCE = BuildingStore.BUNDLED_NEW_RESOURCE + FILE;

    private static volatile BuildingCategorySettings current;
    private static volatile Map<String, String> buildingCategory;
    private static final AtomicLong VERSION = new AtomicLong();

    private BuildingCategories() {}

    /** The live settings, loaded on first use. */
    public static BuildingCategorySettings settings() {
        BuildingCategorySettings s = current;
        if (s != null) return s;
        synchronized (BuildingCategories.class) {
            if (current == null) current = load();
            return current;
        }
    }

    /** Moves on every change and reload. */
    public static long version() {
        return VERSION.get();
    }

    /** Re-read the file and every building's category — a template reload or package switch. */
    public static synchronized void reload() {
        current = load();
        buildingCategory = null;
        VERSION.incrementAndGet();
    }

    /** Forget the building-to-category map; a building was saved, moved or removed. */
    public static void invalidateBuildings() {
        buildingCategory = null;
        VERSION.incrementAndGet();
    }

    /** Replace the settings with {@code next} and write them. Throws when the file can't be written. */
    public static synchronized void update(BuildingCategorySettings next, boolean toSource) throws IOException {
        write(next, toSource);
        current = next;
        VERSION.incrementAndGet();
    }

    /**
     * The category DT building {@code name} sits in (resolved: a deleted category reads as
     * {@link BuildingCategorySettings#BUILDINGS_ID}).
     */
    public static String categoryOf(String name) {
        Map<String, String> map = buildingCategory;
        if (map == null) {
            synchronized (BuildingCategories.class) {
                if (buildingCategory == null) buildingCategory = readBuildingCategories();
                map = buildingCategory;
            }
        }
        return settings().resolve(map.getOrDefault(name, BuildingCategorySettings.BUILDINGS_ID));
    }

    /** True when DT building {@code name} may start in {@code band}. */
    public static boolean buildingUses(String name, TrainPhase band) {
        return settings().categoryUses(categoryOf(name), band);
    }

    /** True when Big Lost City's buildings may start in {@code band}. */
    public static boolean lostCityUses(TrainPhase band) {
        return settings().categoryUses(BuildingCategorySettings.LOST_CITY_ID, band);
    }

    // ---- files ----

    private static BuildingCategorySettings load() {
        try {
            Path file = UserContentPaths.findFile(Buildings.SUBDIR, FILE);
            if (file != null) return BuildingCategorySettings.parse(Files.readString(file, StandardCharsets.UTF_8));
            try (InputStream in = BuildingCategories.class.getResourceAsStream(RESOURCE)) {
                if (in != null) return BuildingCategorySettings.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        } catch (IOException | RuntimeException | LinkageError e) {
            // LinkageError: no game directory (unit tests, samplers) — the defaults are what generated before.
            LOGGER.warn("[DungeonTrain] Unreadable building categories ({}); using the defaults", e.toString());
        }
        return BuildingCategorySettings.defaults();
    }

    private static void write(BuildingCategorySettings settings, boolean toSource) throws IOException {
        String json = settings.toJson();
        Path file = UserContentPaths.activeSubDir(Buildings.SUBDIR).resolve(FILE);
        Files.createDirectories(file.getParent());
        Files.writeString(file, json, StandardCharsets.UTF_8);
        if (!toSource) return;
        Path source = BuildingStore.bundledNewSourceDir();
        if (source == null) return;
        Files.createDirectories(source);
        Files.writeString(source.resolve(FILE), json, StandardCharsets.UTF_8);
    }

    private static Map<String, String> readBuildingCategories() {
        Map<String, String> out = new HashMap<>();
        try {
            for (String name : BuildingRegistry.names()) {
                String category = BuildingMeta.load(name).category();
                if (!BuildingCategorySettings.BUILDINGS_ID.equals(category)) out.put(name, category);
            }
        } catch (RuntimeException | LinkageError e) {
            LOGGER.warn("[DungeonTrain] Building categories unreadable ({}); every building reads as Buildings", e.toString());
        }
        return Map.copyOf(out);
    }
}

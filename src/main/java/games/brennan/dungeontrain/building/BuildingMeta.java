package games.brennan.dungeontrain.building;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.editor.UserContentPaths;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A building's sidecar beside its template, {@code <name>.building.json}: {@code {"weight": 3, "category": "ruins"}}.
 *
 * <p>{@code weight} is a new building's roster weight — how often the new-building slot picks it over the
 * others. A shipped building's weight is its entry in the Lost City structure set, which an edit leaves alone.
 * {@code category} is the {@link BuildingCategory} tab it sits in, and so the bands it may start in; any
 * building, shipped or new, may have one. Without one it is in {@link BuildingCategorySettings#BUILDINGS_ID}.</p>
 */
public record BuildingMeta(int weight, String category) {

    public static final int MIN_WEIGHT = 1;
    public static final int MAX_WEIGHT = 10;
    public static final int DEFAULT_WEIGHT = 3;
    public static final BuildingMeta DEFAULT = new BuildingMeta(DEFAULT_WEIGHT, BuildingCategorySettings.BUILDINGS_ID);

    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String EXT = ".building.json";

    public BuildingMeta {
        weight = clampWeight(weight);
        category = category == null || !BuildingCategory.ID.matcher(category).matches()
            ? BuildingCategorySettings.BUILDINGS_ID : category;
    }

    /** {@code weight} kept within {@link #MIN_WEIGHT}..{@link #MAX_WEIGHT}. */
    public static int clampWeight(int weight) {
        return Math.max(MIN_WEIGHT, Math.min(MAX_WEIGHT, weight));
    }

    /** This meta with {@code weight}. */
    public BuildingMeta withWeight(int newWeight) {
        return new BuildingMeta(newWeight, category);
    }

    /** This meta in category {@code newCategory}. */
    public BuildingMeta withCategory(String newCategory) {
        return new BuildingMeta(weight, newCategory);
    }

    /** {@code name}'s meta: the player's sidecar, else the jar's, else {@link #DEFAULT}. */
    public static BuildingMeta load(String name) {
        Path file = UserContentPaths.findFile(Buildings.SUBDIR, name + EXT);
        try {
            if (file != null) return parse(Files.readString(file, StandardCharsets.UTF_8));
            for (String dir : new String[] {BuildingStore.BUNDLED_NEW_RESOURCE, BuildingStore.SHIPPED_RESOURCE}) {
                try (var in = BuildingMeta.class.getResourceAsStream(dir + name + EXT)) {
                    if (in != null) return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
                }
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Unreadable building sidecar for {}: {} — using the default weight", name, e.toString());
        }
        return DEFAULT;
    }

    /** Write {@code meta} as {@code name}'s sidecar in the active package — and beside its source copy when {@code toSource}. */
    public static void save(String name, BuildingMeta meta, boolean toSource) throws IOException {
        String json = meta.toJson();
        Path file = UserContentPaths.activeSubDir(Buildings.SUBDIR).resolve(name + EXT);
        Files.createDirectories(file.getParent());
        Files.writeString(file, json, StandardCharsets.UTF_8);
        if (!toSource) return;
        Path source = BuildingStore.sourceFileFor(name);
        if (source == null) return;
        Path sidecar = source.resolveSibling(name + EXT);
        Files.createDirectories(sidecar.getParent());
        Files.writeString(sidecar, json, StandardCharsets.UTF_8);
    }

    /** Delete {@code name}'s sidecars from every package. */
    public static boolean delete(String name) throws IOException {
        boolean deleted = false;
        Path file;
        while ((file = UserContentPaths.findFile(Buildings.SUBDIR, name + EXT)) != null) {
            if (!Files.deleteIfExists(file)) break;
            deleted = true;
        }
        return deleted;
    }

    static BuildingMeta parse(String json) {
        JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
        return new BuildingMeta(obj.has("weight") ? obj.get("weight").getAsInt() : DEFAULT_WEIGHT,
            obj.has("category") ? obj.get("category").getAsString() : null);
    }

    /** The sidecar's text; {@code category} only when not the default, so older sidecars re-save unchanged. */
    String toJson() {
        if (BuildingCategorySettings.BUILDINGS_ID.equals(category)) return "{\n  \"weight\": " + weight + "\n}\n";
        return "{\n  \"weight\": " + weight + ",\n  \"category\": \"" + category + "\"\n}\n";
    }
}

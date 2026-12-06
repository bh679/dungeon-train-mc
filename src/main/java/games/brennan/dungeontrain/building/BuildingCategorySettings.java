package games.brennan.dungeontrain.building;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.worldgen.TrainPhase;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Every building category and each band's density, as one immutable value. Every change returns a new
 * settings object; {@link BuildingCategories} holds the live one.
 *
 * <p>The two built-ins always exist, in front: {@link #BUILDINGS_ID} (DT's buildings and players' new
 * ones) and {@link #LOST_CITY_ID} (Big Lost City's, view-only). Their bands and the densities can change;
 * they cannot be renamed or deleted. {@link #defaults()} is what generated before categories existed:
 * both built-ins in the WWOO stretch ({@link TrainPhase#OVERWORLD}) and the Lost City band, the Lost City
 * band at {@link BuildingDensity#CITY} and every other band at {@link BuildingDensity#SPRINKLE}.</p>
 */
public record BuildingCategorySettings(List<BuildingCategory> categories, Map<TrainPhase, BuildingDensity> densities) {

    public static final String BUILDINGS_ID = "buildings";
    public static final String LOST_CITY_ID = "lost_city";

    /**
     * The bands a building can actually stand in. Others either carry non-overworld biomes the building
     * structures refuse (Nether, Deeper Dark, End, the End's void) or drop structure pieces (the old
     * generators, and the void chunks of Chuncks, Spheres and Stacks).
     */
    public static final Set<TrainPhase> HOSTABLE = Collections.unmodifiableSet(EnumSet.of(
        TrainPhase.OVERWORLD, TrainPhase.UPSIDE_DOWN, TrainPhase.LARGE_BIOMES, TrainPhase.AMPLIFIED,
        TrainPhase.LOST_CITY));
    public static final int HOSTABLE_MASK = TrainPhase.toMask(HOSTABLE);

    /** The bands both built-ins start with. */
    public static final int DEFAULT_MASK = TrainPhase.OVERWORLD.bit() | TrainPhase.LOST_CITY.bit();

    public BuildingCategorySettings {
        categories = List.copyOf(withBuiltIns(categories));
        // every hostable band carries its step, so equal settings are equal values
        EnumMap<TrainPhase, BuildingDensity> d = new EnumMap<>(TrainPhase.class);
        for (TrainPhase band : HOSTABLE) {
            BuildingDensity given = densities == null ? null : densities.get(band);
            d.put(band, given != null ? given : defaultDensity(band));
        }
        densities = Collections.unmodifiableMap(d);
    }

    /** What {@code band} generated at before categories: City in the Lost City, Sprinkle elsewhere. */
    static BuildingDensity defaultDensity(TrainPhase band) {
        return band == TrainPhase.LOST_CITY ? BuildingDensity.CITY : BuildingDensity.SPRINKLE;
    }

    /** What generated before categories existed. */
    public static BuildingCategorySettings defaults() {
        return new BuildingCategorySettings(List.of(), Map.of());
    }

    /** True for the two categories that always exist. */
    public static boolean isBuiltIn(String id) {
        return BUILDINGS_ID.equals(id) || LOST_CITY_ID.equals(id);
    }

    /** The category {@code id}, or empty. */
    public Optional<BuildingCategory> find(String id) {
        for (BuildingCategory c : categories) {
            if (c.id().equals(id)) return Optional.of(c);
        }
        return Optional.empty();
    }

    /** {@code id} when it exists, else {@link #BUILDINGS_ID} — where a building with a stale category lives. */
    public String resolve(String id) {
        return find(id).isPresent() ? id : BUILDINGS_ID;
    }

    /** True when category {@code id} (resolved) may start buildings in {@code band}. */
    public boolean categoryUses(String id, TrainPhase band) {
        return find(resolve(id)).map(c -> c.uses(band)).orElse(false);
    }

    /** True when any category may start buildings in {@code band}. */
    public boolean anyUses(TrainPhase band) {
        for (BuildingCategory c : categories) {
            if (c.uses(band)) return true;
        }
        return false;
    }

    /** {@code band}'s density step. */
    public BuildingDensity densityOf(TrainPhase band) {
        BuildingDensity d = densities.get(band);
        return d != null ? d : defaultDensity(band);
    }

    // ---- changes: each returns new settings ----

    /** These settings plus {@code category}, replacing one with its id. */
    public BuildingCategorySettings with(BuildingCategory category) {
        List<BuildingCategory> next = new ArrayList<>(categories.size() + 1);
        boolean replaced = false;
        for (BuildingCategory c : categories) {
            if (c.id().equals(category.id())) {
                next.add(category);
                replaced = true;
            } else {
                next.add(c);
            }
        }
        if (!replaced) next.add(category);
        return new BuildingCategorySettings(next, densities);
    }

    /** These settings without category {@code id}; built-ins are kept. */
    public BuildingCategorySettings without(String id) {
        if (isBuiltIn(id)) return this;
        List<BuildingCategory> next = new ArrayList<>(categories);
        next.removeIf(c -> c.id().equals(id));
        return new BuildingCategorySettings(next, densities);
    }

    /** These settings with {@code band} at {@code density}. */
    public BuildingCategorySettings withDensity(TrainPhase band, BuildingDensity density) {
        EnumMap<TrainPhase, BuildingDensity> d = new EnumMap<>(TrainPhase.class);
        d.putAll(densities);
        d.put(band, density);
        return new BuildingCategorySettings(categories, d);
    }

    // ---- JSON ----

    /** Parse the settings file; anything unreadable falls back to its default. */
    public static BuildingCategorySettings parse(String json) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        List<BuildingCategory> cats = new ArrayList<>();
        if (root.has("categories") && root.get("categories").isJsonArray()) {
            for (JsonElement e : root.getAsJsonArray("categories")) {
                if (!e.isJsonObject()) continue;
                JsonObject o = e.getAsJsonObject();
                String id = o.has("id") ? o.get("id").getAsString() : "";
                if (!BuildingCategory.ID.matcher(id).matches()) continue;
                String name = o.has("name") ? o.get("name").getAsString() : id;
                int mask = 0;
                if (o.has("bands") && o.get("bands").isJsonArray()) {
                    for (JsonElement b : o.getAsJsonArray("bands")) {
                        TrainPhase p = TrainPhase.byToken(b.getAsString());
                        if (p != null) mask |= p.bit();
                    }
                }
                cats.add(new BuildingCategory(id, name, mask));
            }
        }
        EnumMap<TrainPhase, BuildingDensity> dens = new EnumMap<>(TrainPhase.class);
        if (root.has("density") && root.get("density").isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("density").entrySet()) {
                TrainPhase p = TrainPhase.byToken(e.getKey());
                BuildingDensity d = BuildingDensity.byToken(e.getValue().getAsString());
                if (p != null && d != null && HOSTABLE.contains(p)) dens.put(p, d);
            }
        }
        return new BuildingCategorySettings(cats, dens);
    }

    /** The settings file's text: categories in tab order, bands and densities by token. */
    public String toJson() {
        JsonObject root = new JsonObject();
        JsonArray cats = new JsonArray();
        for (BuildingCategory c : categories) {
            JsonObject o = new JsonObject();
            o.addProperty("id", c.id());
            o.addProperty("name", c.name());
            JsonArray bands = new JsonArray();
            for (TrainPhase p : TrainPhase.fromMask(c.bandMask())) bands.add(p.token());
            o.add("bands", bands);
            cats.add(o);
        }
        root.add("categories", cats);
        JsonObject dens = new JsonObject();
        for (TrainPhase p : HOSTABLE) dens.addProperty(p.token(), densityOf(p).token());
        root.add("density", dens);
        return new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(root) + "\n";
    }

    /** {@code cats} with both built-ins present and in front, each id once. */
    private static List<BuildingCategory> withBuiltIns(List<BuildingCategory> cats) {
        Map<String, BuildingCategory> byId = new LinkedHashMap<>();
        if (cats != null) {
            for (BuildingCategory c : cats) byId.putIfAbsent(c.id(), c);
        }
        List<BuildingCategory> out = new ArrayList<>(byId.size() + 2);
        out.add(builtIn(byId.remove(BUILDINGS_ID), BUILDINGS_ID, "Buildings"));
        out.add(builtIn(byId.remove(LOST_CITY_ID), LOST_CITY_ID, "Lost City"));
        out.addAll(byId.values());
        return out;
    }

    /** A built-in keeps its fixed name; its bands come from {@code saved} when there is one. */
    private static BuildingCategory builtIn(BuildingCategory saved, String id, String name) {
        return new BuildingCategory(id, name, saved == null ? DEFAULT_MASK : saved.bandMask());
    }
}

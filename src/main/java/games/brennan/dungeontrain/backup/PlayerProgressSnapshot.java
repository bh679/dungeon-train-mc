package games.brennan.dungeontrain.backup;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A player's cross-world progress as it travels in a backup and comes back in a restore (dp-relay
 * {@code player-progress.js}): per profile, the advancements and half-finished collections
 * ({@code achievements/*.json}) and the perk unlock levels ({@code perks/*.dat}).
 *
 * <pre>
 * { "v": 1,
 *   "advancements": { "&lt;profile&gt;": { "granted": [id], "absorbed": [id],
 *                                     "criteria": { id: [criterion] }, "tainted"?: true } },
 *   "perks": { "&lt;profile&gt;": { "&lt;perk id&gt;": level } } }
 * </pre>
 *
 * <p>{@code granted} / {@code absorbed} keep the store's own split between what it saw earned and what it
 * took on trust, and {@code tainted} says the game had caught that profile's file edited. Immutable.</p>
 */
public record PlayerProgressSnapshot(Map<String, Advancements> advancements, Map<String, Map<String, Integer>> perks) {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final int VERSION = 1;
    /** The relay's limit for the whole block. */
    static final int MAX_BYTES = 400 * 1024;
    /** The relay's highest perk level. */
    static final int MAX_LEVEL = 100_000;
    private static final Pattern PROFILE = Pattern.compile("[a-z][a-z0-9_]{0,39}");

    public static final PlayerProgressSnapshot EMPTY = new PlayerProgressSnapshot(Map.of(), Map.of());

    /** One profile's advancements: finished ones, and the criteria held for half-finished ones. */
    public record Advancements(Set<ResourceLocation> granted, Set<ResourceLocation> absorbed,
                               Map<ResourceLocation, Set<String>> criteria, boolean tainted) {
        public Advancements {
            granted = Set.copyOf(granted);
            absorbed = Set.copyOf(absorbed);
            criteria = Map.copyOf(criteria);
        }

        public boolean isEmpty() {
            return granted.isEmpty() && absorbed.isEmpty() && criteria.isEmpty();
        }

        /** Every finished advancement, earned or on trust. */
        public Set<ResourceLocation> finished() {
            Set<ResourceLocation> all = new LinkedHashSet<>(granted);
            all.addAll(absorbed);
            return all;
        }
    }

    public PlayerProgressSnapshot {
        advancements = Map.copyOf(advancements);
        perks = Map.copyOf(perks);
    }

    public boolean isEmpty() {
        return advancements.values().stream().allMatch(Advancements::isEmpty)
            && perks.values().stream().allMatch(Map::isEmpty);
    }

    // ---------------- Write ----------------

    /** The wire block, or null when there is nothing to save or it is over the relay's limit. */
    JsonObject toUpload() {
        if (isEmpty()) return null;
        JsonObject json = toJson();
        int bytes = json.toString().getBytes(StandardCharsets.UTF_8).length;
        if (bytes <= MAX_BYTES) return json;
        LOGGER.warn("[DungeonTrain] Player backup: progress is {} bytes, over the relay's limit; sending the items without it", bytes);
        return null;
    }

    JsonObject toJson() {
        JsonObject adv = new JsonObject();
        advancements.forEach((profile, a) -> {
            if (a.isEmpty() || !PROFILE.matcher(profile).matches()) return;
            JsonObject o = new JsonObject();
            o.add("granted", ids(a.granted()));
            o.add("absorbed", ids(a.absorbed()));
            JsonObject criteria = new JsonObject();
            a.criteria().forEach((id, held) -> criteria.add(id.toString(), strings(held)));
            o.add("criteria", criteria);
            if (a.tainted()) o.addProperty("tainted", true);
            adv.add(profile, o);
        });
        JsonObject perk = new JsonObject();
        perks.forEach((profile, levels) -> {
            if (levels.isEmpty() || !PROFILE.matcher(profile).matches()) return;
            JsonObject o = new JsonObject();
            levels.forEach((id, level) -> {
                if (level != null && level > 0) o.addProperty(id, Math.min(MAX_LEVEL, level));
            });
            perk.add(profile, o);
        });
        JsonObject out = new JsonObject();
        out.addProperty("v", VERSION);
        out.add("advancements", adv);
        out.add("perks", perk);
        return out;
    }

    private static JsonArray ids(Collection<ResourceLocation> ids) {
        return strings(ids.stream().map(ResourceLocation::toString).toList());
    }

    private static JsonArray strings(Collection<String> values) {
        JsonArray out = new JsonArray();
        values.stream().sorted().forEach(out::add);
        return out;
    }

    // ---------------- Read ----------------

    /** The block in {@code element}, or null when there is none or it holds nothing. A bad entry is dropped, never guessed at. */
    public static PlayerProgressSnapshot parse(JsonElement element) {
        if (element == null || !element.isJsonObject()) return null;
        JsonObject o = element.getAsJsonObject();
        if (intOr(o.get("v"), 0) != VERSION) return null;
        Map<String, Advancements> advancements = new LinkedHashMap<>();
        object(o, "advancements").forEach((profile, value) -> {
            if (!PROFILE.matcher(profile).matches() || !value.isJsonObject()) return;
            JsonObject a = value.getAsJsonObject();
            Map<ResourceLocation, Set<String>> criteria = new LinkedHashMap<>();
            object(a, "criteria").forEach((id, held) -> {
                ResourceLocation location = ResourceLocation.tryParse(id);
                Set<String> names = readStrings(held);
                if (location != null && !names.isEmpty()) criteria.put(location, names);
            });
            JsonElement tainted = a.get("tainted");
            Advancements read = new Advancements(readIds(a.get("granted")), readIds(a.get("absorbed")), criteria,
                tainted != null && tainted.isJsonPrimitive() && tainted.getAsBoolean());
            if (!read.isEmpty()) advancements.put(profile, read);
        });
        Map<String, Map<String, Integer>> perks = new LinkedHashMap<>();
        object(o, "perks").forEach((profile, value) -> {
            if (!PROFILE.matcher(profile).matches() || !value.isJsonObject()) return;
            Map<String, Integer> levels = new LinkedHashMap<>();
            value.getAsJsonObject().asMap().forEach((id, level) -> {
                int n = intOr(level, 0);
                if (n > 0) levels.put(id, Math.min(MAX_LEVEL, n));
            });
            if (!levels.isEmpty()) perks.put(profile, Map.copyOf(levels));
        });
        PlayerProgressSnapshot out = new PlayerProgressSnapshot(advancements, perks);
        return out.isEmpty() ? null : out;
    }

    private static Map<String, JsonElement> object(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonObject() ? e.getAsJsonObject().asMap() : Map.of();
    }

    private static Set<ResourceLocation> readIds(JsonElement e) {
        Set<ResourceLocation> out = new LinkedHashSet<>();
        for (String s : readStrings(e)) {
            ResourceLocation id = ResourceLocation.tryParse(s);
            if (id != null) out.add(id);
        }
        return out;
    }

    private static Set<String> readStrings(JsonElement e) {
        Set<String> out = new LinkedHashSet<>();
        if (e == null || !e.isJsonArray()) return out;
        for (JsonElement s : e.getAsJsonArray()) {
            if (s.isJsonPrimitive() && s.getAsJsonPrimitive().isString()) out.add(s.getAsString());
        }
        return out;
    }

    private static int intOr(JsonElement e, int fallback) {
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? e.getAsInt() : fallback;
    }
}

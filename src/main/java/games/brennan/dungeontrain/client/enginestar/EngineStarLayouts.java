package games.brennan.dungeontrain.client.enginestar;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * The Engine Star layouts a player can pick instead of the default one from {@code tree.json} (Options >
 * Dungeon Train > Train, "Star layout"): {@code assets/dungeontrain/engine_star/layouts.json}, each perk's 3D
 * place, {@code [east, up, south]} in the tree's map units round The Engine. Made by the local 3D editor's
 * {@code scripts/perks/editor/engine-star/gen-presets.mjs}. Only the 3D Engine Star reads them; the 2D menu,
 * sky and nap keep the tree's own map. A perk a layout doesn't list stays where the tree puts it.
 */
public final class EngineStarLayouts {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final String RESOURCE = "/assets/dungeontrain/engine_star/layouts.json";
    /** The id of the tree's own layout: no override. */
    public static final String DEFAULT = "bands";

    private static volatile Map<String, Map<String, double[]>> bundled;

    private EngineStarLayouts() {}

    /** The points of layout {@code id}, perk id to {@code [east, up, south]}; empty for the default or an unknown id. */
    public static Map<String, double[]> points(String id) {
        if (id == null || DEFAULT.equals(id)) return Map.of();
        return all().getOrDefault(id, Map.of());
    }

    static Map<String, Map<String, double[]>> all() {
        Map<String, Map<String, double[]>> got = bundled;
        if (got == null) {
            got = load();
            bundled = got;
        }
        return got;
    }

    private static Map<String, Map<String, double[]>> load() {
        try (InputStream in = EngineStarLayouts.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                LOGGER.warn("[DungeonTrain] Engine Star layouts missing: {}", RESOURCE);
                return Map.of();
            }
            return parse(new StringReader(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
        } catch (IOException | RuntimeException e) {
            LOGGER.error("[DungeonTrain] Engine Star layouts invalid; the default layout is used", e);
            return Map.of();
        }
    }

    /** Parse the layouts file: {@code {"layouts": {id: {perkId: [east, up, south]}}}}. */
    static Map<String, Map<String, double[]>> parse(Reader reader) {
        JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
        Map<String, Map<String, double[]>> out = new HashMap<>();
        for (Map.Entry<String, JsonElement> layout : root.getAsJsonObject("layouts").entrySet()) {
            Map<String, double[]> points = new HashMap<>();
            for (Map.Entry<String, JsonElement> perk : layout.getValue().getAsJsonObject().entrySet()) {
                var a = perk.getValue().getAsJsonArray();
                if (a.size() != 3) throw new IllegalArgumentException("layout " + layout.getKey() + ": " + perk.getKey() + " is not [east, up, south]");
                double[] v = {a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble()};
                for (double d : v) {
                    if (!Double.isFinite(d)) throw new IllegalArgumentException("layout " + layout.getKey() + ": " + perk.getKey() + " not finite");
                }
                points.put(perk.getKey(), v);
            }
            out.put(layout.getKey(), Map.copyOf(points));
        }
        return Map.copyOf(out);
    }
}

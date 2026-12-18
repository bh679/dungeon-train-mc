package games.brennan.dungeontrain.client.enginestar;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeonperks.client.enginestar.EngineStarLayouts;
import games.brennan.dungeonperks.perks.PerkTree;
import games.brennan.dungeonperks.perks.PerkTreeLoader;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.trainperks.host.TrainPerksHost;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Dungeon Train's Engine Star layouts (its own layouts.json, read by Dungeon Perks through the host) cover every
 * choice in Options and place every perk. The layout maths are tested in Dungeon Perks.
 */
class EngineStarLayoutsTest {

    private static final String LAYOUTS = "/assets/dungeontrain/engine_star/layouts.json";

    @Test
    void everyChoiceButTheDefaultShipsAndPlacesEveryPerk() throws Exception {
        assertEquals(EngineStarLayouts.DEFAULT, ClientDisplayConfig.STAR_LAYOUT_IDS.get(0), "bands is the default");
        JsonObject layouts;
        try (InputStream in = Objects.requireNonNull(TrainPerksHost.class.getResourceAsStream(LAYOUTS), LAYOUTS)) {
            layouts = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("layouts");
        }
        assertEquals(ClientDisplayConfig.STAR_LAYOUT_IDS.size() - 1, layouts.size(), "one file entry per non-default choice");
        PerkTree tree = PerkTreeLoader.get();
        for (String id : ClientDisplayConfig.STAR_LAYOUT_IDS.subList(1, ClientDisplayConfig.STAR_LAYOUT_IDS.size())) {
            JsonObject points = layouts.getAsJsonObject(id);
            assertNotNull(points, id + " is missing from " + LAYOUTS);
            for (PerkTree.Perk p : tree.perks()) {
                if (p.isRoot()) continue;
                assertNotNull(points.get(p.id()), id + " has no place for " + p.id() + ": rerun scripts/perks/editor/engine-star/gen-presets.mjs");
            }
        }
    }
}

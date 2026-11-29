package games.brennan.dungeontrain.client.enginestar;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.RepoPaths;
import games.brennan.dungeontrain.perks.PerkTree;
import games.brennan.dungeontrain.perks.PerkTreeLoader;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * The local 3D editor ({@code scripts/perks/editor/engine-star/layout.js}) draws the Engine Star with its own
 * copy of this layout. Both are held to one golden, {@code layout-fixture.json} (its JS twin is
 * {@code test_layout.mjs}), so the editor shows stars exactly where the game puts them.
 */
class EngineStarLayoutFixtureTest {

    private static final Path FIXTURE = RepoPaths.root().resolve("scripts/perks/editor/engine-star/layout-fixture.json");

    @Test
    void javaLayoutMatchesTheEditorsGolden() throws IOException {
        JsonObject fixture = JsonParser.parseString(Files.readString(FIXTURE)).getAsJsonObject();
        PerkTree tree = PerkTreeLoader.parse(new StringReader(fixture.get("tree").toString()));
        EngineStarLayout layout = EngineStarLayout.of(tree);
        JsonObject expected = fixture.getAsJsonObject("expected");

        JsonObject perks = expected.getAsJsonObject("perks");
        assertEquals(tree.perks().size(), perks.size(), "golden lists every perk");
        for (Map.Entry<String, com.google.gson.JsonElement> e : perks.entrySet()) {
            double[] got = layout.position(e.getKey());
            assertNotNull(got, e.getKey());
            assertArrayEquals(vec(e.getValue().getAsJsonArray()), got, 1e-8, e.getKey());
        }
        JsonObject classes = expected.getAsJsonObject("classes");
        for (PerkTree.PerkClass c : tree.classes()) {
            assertArrayEquals(vec(classes.getAsJsonArray(c.id())), EngineStarScene.classAnchor(tree, layout, c.id()), 1e-8,
                c.id());
        }
    }

    private static double[] vec(JsonArray a) {
        return new double[] {a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble()};
    }
}

package games.brennan.dungeontrain.advancement;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.DungeonTrain;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** Uneasy Alliance must refuse a ghast anywhere in the Nether band, not only where the biome is the Nether's. */
class UneasyAllianceAdvancementTest {

    private static final String PATH = "/data/minecraft/advancement/nether/uneasy_alliance.json";

    @Test
    void refusesGhastsInTheNetherBand() throws IOException {
        JsonArray terms = load().getAsJsonObject("criteria").getAsJsonObject("killed_ghast")
            .getAsJsonObject("conditions").getAsJsonArray("entity");
        assertEquals(3, terms.size());

        JsonObject ghast = terms.get(0).getAsJsonObject().getAsJsonObject("predicate");
        assertEquals("minecraft:ghast", ghast.get("type").getAsString());
        assertEquals("minecraft:overworld", ghast.getAsJsonObject("location").get("dimension").getAsString());

        JsonObject biome = invertedTerm(terms, 1);
        assertEquals("#minecraft:is_nether", biome.getAsJsonObject("predicate").getAsJsonObject("location")
            .get("biomes").getAsString());

        assertEquals(DungeonTrain.MOD_ID + ":" + InNetherBandCondition.ID,
            invertedTerm(terms, 2).get("condition").getAsString());
    }

    private static JsonObject invertedTerm(JsonArray terms, int index) {
        JsonObject term = terms.get(index).getAsJsonObject();
        assertEquals("minecraft:inverted", term.get("condition").getAsString());
        return term.getAsJsonObject("term");
    }

    private static JsonObject load() throws IOException {
        try (InputStream in = UneasyAllianceAdvancementTest.class.getResourceAsStream(PATH)) {
            assertNotNull(in, PATH);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}

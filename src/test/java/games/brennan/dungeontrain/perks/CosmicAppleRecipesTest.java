package games.brennan.dungeontrain.perks;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.RepoPaths;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The upper apple tiers are crafted from Cosmic Apples plus diamond blocks. */
final class CosmicAppleRecipesTest {

    private static final String APPLE = "dungeontrain:cosmic_apple";
    private static final String DIAMOND_BLOCK = "minecraft:diamond_block";

    @ParameterizedTest(name = "{0}: {1} apples + {2} diamond blocks")
    @CsvSource({"celestial_bite, 4, 1", "violet_core, 7, 2"})
    @DisplayName("upgrade recipe takes the right apples and diamond blocks")
    void recipeShape(String name, int apples, int blocks) throws IOException {
        Path file = RepoPaths.resources().resolve("data/dungeontrain/recipe/" + name + ".json");
        JsonObject recipe = JsonParser.parseString(Files.readString(file)).getAsJsonObject();

        assertEquals("minecraft:crafting_shapeless", recipe.get("type").getAsString());
        assertEquals(Map.of(APPLE, apples, DIAMOND_BLOCK, blocks), countIngredients(recipe.getAsJsonArray("ingredients")));

        JsonObject result = recipe.getAsJsonObject("result");
        assertEquals("dungeontrain:" + name, result.get("id").getAsString());
        assertEquals(1, result.get("count").getAsInt());
    }

    private static Map<String, Integer> countIngredients(JsonArray ingredients) {
        Map<String, Integer> counts = new TreeMap<>();
        for (JsonElement e : ingredients) {
            counts.merge(e.getAsJsonObject().get("item").getAsString(), 1, Integer::sum);
        }
        return counts;
    }
}

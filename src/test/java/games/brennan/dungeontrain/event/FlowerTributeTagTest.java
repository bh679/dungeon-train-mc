package games.brennan.dungeontrain.event;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What counts as planting a tribute: the shipped {@link FlowerTributeEvents#TRIBUTE_FLOWERS} block tag. */
class FlowerTributeTagTest {

    @Test
    @DisplayName("Flowers and saplings count, with the End flowers no vanilla tag holds")
    void flowersAndSaplingsCount() throws IOException {
        Set<String> tags = new HashSet<>();
        Set<String> blocks = new HashSet<>();
        for (JsonElement value : values()) {
            String id = idOf(value);
            (id.startsWith("#") ? tags : blocks).add(id);
        }
        assertEquals(Set.of("#minecraft:small_flowers", "#minecraft:tall_flowers", "#minecraft:saplings"), tags);
        assertEquals(Set.of(
            "betterend:aeridium", "betterend:blooming_cooksonia", "betterend:flamaea", "betterend:globulagus",
            "betterend:lutebus", "betterend:needlegrass", "betterend:orango", "betterend:tenanea_flowers",
            "betterend:blossom_berry_seed", "betterend:blue_vine_seed", "betterend:end_lily_seed",
            "betterend:end_lotus_seed", "betterend:glowing_pillar_seed", "betterend:lumecorn_seed"), blocks);
    }

    @Test
    @DisplayName("A modded flower is optional, or the whole tag fails to load without its mod")
    void moddedFlowersAreOptional() throws IOException {
        for (JsonElement value : values()) {
            String id = idOf(value);
            if (id.startsWith("#minecraft:") || id.startsWith("minecraft:")) continue;
            assertTrue(value.isJsonObject() && !value.getAsJsonObject().get("required").getAsBoolean(), id);
        }
    }

    private static String idOf(JsonElement value) {
        return value.isJsonObject() ? value.getAsJsonObject().get("id").getAsString() : value.getAsString();
    }

    private static JsonArray values() throws IOException {
        String path = "/data/dungeontrain/tags/block/" + FlowerTributeEvents.TRIBUTE_FLOWERS.location().getPath() + ".json";
        try (InputStream in = FlowerTributeTagTest.class.getResourceAsStream(path)) {
            assertNotNull(in, path);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("values");
        }
    }
}

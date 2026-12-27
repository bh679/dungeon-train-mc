package games.brennan.dungeontrain.event;

import com.google.gson.JsonObject;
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

/** What counts as planting a tribute: the shipped {@link FlowerTributeEvents#TRIBUTE_FLOWERS} block tag. */
class FlowerTributeTagTest {

    @Test
    @DisplayName("Flowers and saplings both count, and nothing else does")
    void flowersAndSaplingsCount() throws IOException {
        String path = "/data/dungeontrain/tags/block/" + FlowerTributeEvents.TRIBUTE_FLOWERS.location().getPath() + ".json";
        try (InputStream in = FlowerTributeTagTest.class.getResourceAsStream(path)) {
            assertNotNull(in, path);
            JsonObject tag = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            Set<String> values = new HashSet<>();
            tag.getAsJsonArray("values").forEach(v -> values.add(v.getAsString()));
            assertEquals(Set.of("#minecraft:small_flowers", "#minecraft:tall_flowers", "#minecraft:saplings"), values);
        }
    }
}

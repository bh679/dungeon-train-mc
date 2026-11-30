package games.brennan.dungeontrain.item;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.RepoPaths;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CosmicAppleEnderChestRefusalTest {

    @Test
    void everyLineHasEnglishText() throws IOException {
        Path lang = RepoPaths.root().resolve("src/main/resources/assets/dungeontrain/lang/en_us.json");
        JsonObject json = JsonParser.parseString(Files.readString(lang, StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals(3, CosmicAppleEnderChestRefusal.MESSAGE_KEYS.size());
        for (String key : CosmicAppleEnderChestRefusal.MESSAGE_KEYS) {
            assertTrue(json.has(key), "en_us.json is missing " + key);
            assertFalse(json.get(key).getAsString().isBlank(), key + " is blank");
        }
    }

    @Test
    void cooldownHoldsForASecond() {
        assertTrue(CosmicAppleEnderChestRefusal.cooledDown(null, 100L));
        assertFalse(CosmicAppleEnderChestRefusal.cooledDown(100L, 100L));
        assertFalse(CosmicAppleEnderChestRefusal.cooledDown(100L, 119L));
        assertTrue(CosmicAppleEnderChestRefusal.cooledDown(100L, 120L));
        // Game time going backwards (another world) never locks the message out.
        assertTrue(CosmicAppleEnderChestRefusal.cooledDown(500L, 100L));
    }
}

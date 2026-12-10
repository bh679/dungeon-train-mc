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

class CosmicAppleDriftNoticeTest {

    @Test
    void everyLineHasEnglishText() throws IOException {
        Path lang = RepoPaths.root().resolve("src/main/resources/assets/dungeontrain/lang/en_us.json");
        JsonObject json = JsonParser.parseString(Files.readString(lang, StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals(2, CosmicAppleDriftNotice.MESSAGE_KEYS.size());
        for (String key : CosmicAppleDriftNotice.MESSAGE_KEYS) {
            assertTrue(json.has(key), "en_us.json is missing " + key);
            assertFalse(json.get(key).getAsString().isBlank(), key + " is blank");
            assertTrue(CosmicAppleDriftNotice.isMessageKey(key));
        }
        assertFalse(CosmicAppleDriftNotice.isMessageKey(CosmicAppleEnderChestRefusal.MESSAGE_KEYS.get(0)));
    }
}

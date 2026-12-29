package games.brennan.dungeontrain.registry;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The name, tooltip and icon Degeneration is shown with. */
final class DegenerationEffectTest {

    @Test
    @DisplayName("name, tooltip and icon are all there")
    void textAndIcon() throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/assets/dungeontrain/lang/en_us.json")) {
            assertNotNull(in);
            JsonObject lang = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            assertTrue(lang.has("effect.dungeontrain.degeneration"));
            assertTrue(lang.has("effect.dungeontrain.degeneration.description"));
        }
        assertNotNull(getClass().getResource("/assets/dungeontrain/textures/mob_effect/degeneration.png"));
    }
}

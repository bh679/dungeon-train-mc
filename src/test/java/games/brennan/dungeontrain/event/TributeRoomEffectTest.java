package games.brennan.dungeontrain.event;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The "Tribute Room" marker: its icon and text exist. */
final class TributeRoomEffectTest {

    private static JsonObject json(String path) throws IOException {
        try (Reader in = new InputStreamReader(
                TributeRoomEffectTest.class.getResourceAsStream(path), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(in).getAsJsonObject();
        }
    }

    @Test
    @DisplayName("name, tooltip and the powered minecart icon are all there")
    void textAndIcon() throws IOException {
        JsonObject lang = json("/assets/dungeontrain/lang/en_us.json");
        assertTrue(lang.has("effect.dungeontrain.tribute_room"));
        assertTrue(lang.has("effect.dungeontrain.tribute_room.description"));
        long icons = json("/assets/minecraft/atlases/mob_effects.json").getAsJsonArray("sources").asList().stream()
            .map(s -> s.getAsJsonObject())
            .filter(s -> s.get("sprite").getAsString().equals("dungeontrain:tribute_room"))
            .filter(s -> s.get("resource").getAsString().equals("minecraft:item/furnace_minecart"))
            .count();
        assertEquals(1, icons);
    }
}

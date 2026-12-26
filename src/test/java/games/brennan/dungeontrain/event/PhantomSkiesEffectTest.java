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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The "Phantom Skies" marker: how long it outlasts the danger, and that its icon and text exist. */
final class PhantomSkiesEffectTest {

    private static JsonObject json(String path) throws IOException {
        try (Reader in = new InputStreamReader(
                PhantomSkiesEffectTest.class.getResourceAsStream(path), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(in).getAsJsonObject();
        }
    }

    @Test
    @DisplayName("the icon comes off two seconds after the last dangerous poll, not before")
    void graceIsTwoSeconds() {
        assertEquals(40, PhantomSkiesEffectEvents.OFF_GRACE_POLLS * PhantomSkiesEffectEvents.CHECK_INTERVAL_TICKS);
        assertFalse(PhantomSkiesEffectEvents.graceOver(1));
        assertFalse(PhantomSkiesEffectEvents.graceOver(PhantomSkiesEffectEvents.OFF_GRACE_POLLS - 1));
        assertTrue(PhantomSkiesEffectEvents.graceOver(PhantomSkiesEffectEvents.OFF_GRACE_POLLS));
    }

    @Test
    @DisplayName("name, tooltip and icon are all there")
    void textAndIcon() throws IOException {
        JsonObject lang = json("/assets/dungeontrain/lang/en_us.json");
        assertTrue(lang.has("effect.dungeontrain.phantom_skies"));
        assertTrue(lang.has("effect.dungeontrain.phantom_skies.description"));
        long icons = json("/assets/minecraft/atlases/mob_effects.json").getAsJsonArray("sources").asList().stream()
            .filter(s -> s.getAsJsonObject().get("sprite").getAsString().equals("dungeontrain:phantom_skies"))
            .count();
        assertEquals(1, icons);
    }
}

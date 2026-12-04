package games.brennan.dungeontrain.editor;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.track.variant.TrackKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The overworld (Default) track stage reads like the overworld line — deepslate pillars, basalt and
 * cobblestone track — not like the tunnels, which once outweighed everything in the bake and made it
 * stone bricks and copper.
 */
final class TrackStageDefaultPaletteTest {

    private static JsonObject defaultPalette() throws Exception {
        try (InputStream in = TrackStageDefaultPaletteTest.class.getResourceAsStream(TrackStageStore.BUNDLED_RESOURCE)) {
            assertNotNull(in, "track_stages.json ships");
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                .getAsJsonObject().getAsJsonObject("default");
        }
    }

    @Test
    @DisplayName("Default band: deepslate stone set, locked, and no stone bricks, copper or mud anywhere")
    void defaultIsDeepslate() throws Exception {
        JsonObject p = defaultPalette();
        assertEquals("deepslate", p.get("stone").getAsString());
        assertTrue(p.get("stoneLocked").getAsBoolean(), "a re-bake keeps the stone set");
        assertEquals("minecraft:polished_deepslate", p.getAsJsonArray("solid").get(0).getAsString());
        for (String key : List.of("solid", "stairs", "slabs")) {
            JsonArray arr = p.getAsJsonArray(key);
            for (int i = 0; i < arr.size(); i++) {
                String id = arr.get(i).getAsString();
                assertFalse(id.contains("stone_brick") || id.contains("copper") || id.contains("mud"),
                    key + " slot " + i + " is " + id);
            }
        }
    }

    @Test
    @DisplayName("A band is baked from the line itself, not tunnels, entrances or platforms")
    void bakedFromLineKinds() {
        assertTrue(TrackStagePaletteBaker.LINE_KINDS.contains(TrackKind.TILE));
        assertTrue(TrackStagePaletteBaker.LINE_KINDS.contains(TrackKind.PILLAR_MIDDLE));
        assertTrue(TrackStagePaletteBaker.LINE_KINDS.contains(TrackKind.ADJUNCT_STAIRS));
        assertFalse(TrackStagePaletteBaker.LINE_KINDS.contains(TrackKind.TUNNEL_SECTION));
        assertFalse(TrackStagePaletteBaker.LINE_KINDS.contains(TrackKind.ADJUNCT_STAIRS_ENTRANCE));
        assertFalse(TrackStagePaletteBaker.LINE_KINDS.contains(TrackKind.ADJUNCT_STAIRS_PLATFORM));
    }
}

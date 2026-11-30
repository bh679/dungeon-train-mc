package games.brennan.dungeontrain.cheat;

import games.brennan.dungeontrain.cheat.PolytonePackIntegrity.Entry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which Polytone resources change brightness or fog. Pure. */
class PolytonePackIntegrityTest {

    private static final String PACK = "file/test.zip";

    private static List<String> judge(String location, String text) {
        return PolytonePackIntegrity.offending(List.of(new Entry(location, PACK, text)));
    }

    @Test
    @DisplayName("Colormaps, textures and sounds are fine")
    void cosmeticsPass() {
        assertTrue(judge("minecraft:polytone/colormaps/grass.png", null).isEmpty());
        assertTrue(judge("minecraft:polytone/variant_textures/oak.json", "{\"targets\":[\"oak_log\"]}").isEmpty());
        assertTrue(judge("minecraft:polytone/biome_modifiers/plains.json",
            "{\"fog_color\":\"#ff0000\",\"sky_color\":\"#00ff00\"}").isEmpty(), "fog colour alone");
        assertTrue(judge("minecraft:polytone/dimension_modifiers/overworld.json",
            "{\"fog_colormap\":\"x\",\"sky_colormap\":\"y\"}").isEmpty(), "colours alone");
        assertTrue(judge("minecraft:optifine/color.properties", "text.xpbar=55ff55\n").isEmpty());
    }

    @Test
    @DisplayName("Any custom lightmap, in any of the three formats, counts")
    void lightmapsCount() {
        assertEquals(List.of(PACK + ": minecraft:polytone/lightmaps/overworld.png"),
            judge("minecraft:polytone/lightmaps/overworld.png", null));
        assertEquals(1, judge("minecraft:optifine/lightmap/world0.png", null).size());
        assertEquals(1, judge("minecraft:colormatic/lightmap/overworld.png", null).size());
        assertEquals(1, judge("mypack:polytone/lightmaps/overworld.json", "{}").size(), "any namespace");
    }

    @Test
    @DisplayName("Fullbright and fog switches in dimension, biome and fluid modifiers count")
    void keyedSwitchesCount() {
        assertEquals(1, judge("minecraft:polytone/dimension_modifiers/overworld.json",
            "{ \"force_bright_lightmap\" : true }").size());
        assertEquals(1, judge("minecraft:polytone/dimension_effects/the_nether.json",
            "{\"no_night_fog_darken\":true}").size(), "Polytone's alias folder");
        assertEquals(1, judge("minecraft:polytone/biome_modifiers/plains.json", "{\"fog_end\": 512}").size());
        assertEquals(1, judge("minecraft:polytone/fluid_modifiers/water.json", "{\"fog_radius\": 96}").size());
        assertEquals(1, judge("minecraft:polytone/block_modifiers/stone.json", "{\"can_occlude\": false}").size(),
            "see-through blocks");
    }

    @Test
    @DisplayName("Blindness and Darkness fog distance in the colour file count, in either format")
    void colorFileFogCounts() {
        assertEquals(1, judge("minecraft:polytone/colors.json", "{\"darkness_fog_distance\": 200}").size());
        assertEquals(1, judge("minecraft:optifine/color.properties", "blindness_fog_distance=200\n").size());
    }

    @Test
    @DisplayName("Post shaders and coloured lights count whatever they hold")
    void renderSurfacesCount() {
        assertEquals(1, judge("minecraft:polytone/post_chains/bright.json", "{}").size());
        assertEquals(1, judge("minecraft:polytone/shader_modifiers/x.json", "{}").size());
        assertEquals(1, judge("minecraft:polytone/colored_lights/torch.json", "{}").size());
    }

    @Test
    @DisplayName("A modifier that can't be read fails closed")
    void unreadableFailsClosed() {
        assertEquals(1, judge("minecraft:polytone/dimension_modifiers/overworld.json", null).size());
    }

    @Test
    @DisplayName("A mod jar's own resources are not a player's pack")
    void modOwnPacksSkipped() {
        List<String> found = PolytonePackIntegrity.offending(List.of(
            new Entry("polytone:polytone/lightmaps/gui.png", "mod/polytone", null),
            new Entry("minecraft:polytone/lightmaps/overworld.png", "vanilla", null),
            new Entry("minecraft:polytone/lightmaps/overworld.png", "mod_resources", null)));
        assertTrue(found.isEmpty());
    }
}

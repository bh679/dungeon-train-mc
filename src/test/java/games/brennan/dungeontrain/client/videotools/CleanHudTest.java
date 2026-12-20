package games.brennan.dungeontrain.client.videotools;

import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the clean HUD takes off the screen, and what it must leave there. */
class CleanHudTest {

    @Test
    void hidesChatAndDebugText() {
        for (ResourceLocation layer : List.of(VanillaGuiLayers.CHAT, VanillaGuiLayers.DEBUG_OVERLAY,
                ResourceLocation.parse("dungeontrain:train_debug_hud"),
                ResourceLocation.parse("dungeontrain:shader_diagnostics_hud"),
                ResourceLocation.parse("dungeontrain:wind_debug_hud"),
                ResourceLocation.parse("playermob:version_hud"))) {
            assertTrue(CleanHud.hidesLayer(layer), layer + " should be hidden");
        }
    }

    /** The effects layer stays: only the Free Play and Test icons are hidden, one by one. */
    @Test
    void keepsTheHotbarAndTheRestOfTheGame() {
        for (ResourceLocation layer : List.of(VanillaGuiLayers.HOTBAR, VanillaGuiLayers.CROSSHAIR,
                VanillaGuiLayers.PLAYER_HEALTH, VanillaGuiLayers.FOOD_LEVEL, VanillaGuiLayers.ARMOR_LEVEL,
                VanillaGuiLayers.EXPERIENCE_BAR, VanillaGuiLayers.BOSS_OVERLAY, VanillaGuiLayers.EFFECTS,
                VanillaGuiLayers.OVERLAY_MESSAGE, VanillaGuiLayers.TITLE)) {
            assertFalse(CleanHud.hidesLayer(layer), layer + " should stay");
        }
    }
}

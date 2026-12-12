package games.brennan.dungeontrain.compat.jei;

import games.brennan.dungeontrain.client.ClientOptionsTab;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JeiGateTest {

    @Test
    @DisplayName("JEI is off by default, before and after the config loads")
    void offByDefault() {
        assertFalse(ClientDisplayConfig.DEFAULT_JEI_ENABLED);
        assertFalse(ClientDisplayConfig.isJeiEnabled());
    }

    @Test
    @DisplayName("Only JEI's recipe screen is blocked")
    void recipeScreenMatch() {
        assertTrue(JeiGate.isJeiRecipeScreen("mezz.jei.gui.recipes.RecipesGui"));
        assertFalse(JeiGate.isJeiRecipeScreen("net.minecraft.client.gui.screens.inventory.InventoryScreen"));
        assertFalse(JeiGate.isJeiRecipeScreen(null));
    }

    @Test
    @DisplayName("The Mods tab leads with the JEI row")
    void modsTabRow() {
        assertEquals(ClientOptionsTab.Row.JEI,
                ClientOptionsTab.rowsFor(ClientOptionsTab.MODS, false, false, true).get(0));
    }
}

package games.brennan.dungeontrain.registry;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Who sees perk items in the creative tabs (ModCreativeTabs#perkItemsVisible). */
class PerkItemsVisibleTest {

    @Test
    void releaseBuildWithNoPerksWorldHidesThem() {
        assertFalse(ModCreativeTabs.perkItemsVisible(false, false, () -> false));
    }

    @Test
    void releaseBuildAfterAPerksWorldShowsThem() {
        assertTrue(ModCreativeTabs.perkItemsVisible(false, false, () -> true));
    }

    @Test
    void devBuildShowsThemWithoutAskingTheMarker() {
        assertTrue(ModCreativeTabs.perkItemsVisible(false, true, () -> { throw new AssertionError("read"); }));
    }

    @Test
    void launchShowsThemToEveryone() {
        assertTrue(ModCreativeTabs.perkItemsVisible(true, false, () -> false));
    }
}

package games.brennan.dungeontrain.difficulty;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Tests for {@link AbilityCurve} and the start level of each ability on it. */
final class AbilityCurveTest {

    @Test
    @DisplayName("5% at the first level, 4 points more every 50 levels, at most 50%")
    void curve() {
        assertEquals(0.0, AbilityCurve.share(199, 200));
        assertEquals(0.05, AbilityCurve.share(200, 200), 1e-9);
        assertEquals(0.07, AbilityCurve.share(225, 200), 1e-9);
        assertEquals(0.09, AbilityCurve.share(250, 200), 1e-9);
        assertEquals(0.21, AbilityCurve.share(400, 200), 1e-9);
        assertEquals(0.498, AbilityCurve.share(760, 200), 1e-9);
        assertEquals(0.50, AbilityCurve.share(763, 200), 1e-9);
        assertEquals(0.50, AbilityCurve.share(5000, 200), 1e-9);
    }

    @Test
    @DisplayName("build from 200, cobwebs from 300, exits from 400, pearls from 500")
    void startLevels() {
        assertShares(199, 0, 0, 0, 0);
        assertShares(200, 0.05, 0, 0, 0);
        assertShares(299, 0.1292, 0, 0, 0);
        assertShares(300, 0.13, 0.05, 0, 0);
        assertShares(399, 0.2092, 0.1292, 0, 0);
        assertShares(400, 0.21, 0.13, 0.05, 0);
        assertShares(499, 0.2892, 0.2092, 0.1292, 0);
        assertShares(500, 0.29, 0.21, 0.13, 0.05);
        assertShares(700, 0.45, 0.37, 0.29, 0.21);
        assertShares(900, 0.50, 0.50, 0.45, 0.37);
        assertShares(1063, 0.50, 0.50, 0.50, 0.50);
    }

    private static void assertShares(int level, double build, double webs, double exits, double pearls) {
        assertEquals(build, BlockPlacers.chance(level), 1e-9, "build at " + level);
        assertEquals(webs, WebTrappers.chance(level), 1e-9, "webs at " + level);
        // Rolled among the builders only, so the share of all mobs is the two chances together.
        assertEquals(exits, BlockPlacers.chance(level) * BlockPlacers.exitChanceForBuilder(level), 1e-9, "exits at " + level);
        assertEquals(pearls, PearlThrowers.chance(level), 1e-9, "pearls at " + level);
    }

    @Test
    @DisplayName("supplies grow with the level, up to a limit")
    void supplies() {
        assertEquals(0, WebTrappers.maxWebs(299));
        assertEquals(2, WebTrappers.maxWebs(300));
        assertEquals(6, WebTrappers.maxWebs(500));
        assertEquals(16, WebTrappers.maxWebs(1000));
        assertEquals(63, WebTrappers.maxWebs(3399));
        assertEquals(64, WebTrappers.maxWebs(3400));
        assertEquals(64, WebTrappers.maxWebs(9000));
        assertEquals(0, PearlThrowers.maxPearls(499));
        assertEquals(2, PearlThrowers.maxPearls(500));
        assertEquals(3, PearlThrowers.maxPearls(600));
        assertEquals(8, PearlThrowers.maxPearls(1100));
        assertEquals(31, PearlThrowers.maxPearls(3499));
        assertEquals(32, PearlThrowers.maxPearls(3500));
        assertEquals(32, PearlThrowers.maxPearls(9000));
    }

    @Test
    @DisplayName("pearls only bring a mob back until 600; by 1100 every mob with pearls also throws them at a player")
    void closingIn() {
        assertEquals(0.0, PearlThrowers.closeInShare(500));
        assertEquals(0.0, PearlThrowers.closeInShare(600));
        assertEquals(0.002, PearlThrowers.closeInShare(601), 1e-9);
        assertEquals(0.5, PearlThrowers.closeInShare(850), 1e-9);
        assertEquals(1.0, PearlThrowers.closeInShare(1100));
        assertEquals(1.0, PearlThrowers.closeInShare(9000));
    }
}

package games.brennan.dungeontrain.perks.tier1;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Craft Level Stats on combining two items: never rerolls below the primary. */
class CraftLevelStatsCombineTest {

    private static final double EPS = 1e-9;

    @Test
    void higherSecondaryRollsBetweenTheTwo() {
        assertEquals(5.0, CraftLevelStats.mergedAmount(5.0, 8.0, 0.0), EPS);
        assertEquals(6.5, CraftLevelStats.mergedAmount(5.0, 8.0, 0.5), EPS);
        for (double u = 0; u < 1; u += 0.01) {
            double v = CraftLevelStats.mergedAmount(5.0, 8.0, u);
            assertTrue(v >= 5.0 && v <= 8.0);
        }
    }

    @Test
    void higherOrEqualPrimaryIsKept() {
        assertEquals(8.0, CraftLevelStats.mergedAmount(8.0, 5.0, 0.9), EPS);
        assertEquals(5.0, CraftLevelStats.mergedAmount(5.0, 5.0, 0.9), EPS);
    }

    @Test
    void attackSpeedLessNegativeIsHigher() {
        // -2.0 (faster) primary beats a -2.4 secondary.
        assertEquals(-2.0, CraftLevelStats.mergedAmount(-2.0, -2.4, 0.7), EPS);
        double v = CraftLevelStats.mergedAmount(-2.4, -2.0, 0.5);
        assertEquals(-2.2, v, EPS);
    }

    @Test
    void primaryIsLeftThenHigher() {
        // 3-wide grid: index 1 (col 1) vs index 3 (col 0, row 1): the left one wins.
        assertFalse(CraftLevelStats.firstIsPrimary(1, 3, 3));
        // Same column 0: row 0 beats row 1.
        assertTrue(CraftLevelStats.firstIsPrimary(0, 3, 3));
        // Same row: left column wins.
        assertTrue(CraftLevelStats.firstIsPrimary(0, 1, 2));
    }
}

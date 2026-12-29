package games.brennan.dungeontrain.trainperks;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class AppleOddsTest {

    /** Deepest level checked: far past any real run. */
    private static final int DEEP = 5000;

    @ParameterizedTest(name = "Diff-Level {0}: about {1}% Bites, {2}% Cores")
    @CsvSource({"150, 36.7, 10", "200, 42.4, 16", "300, 46.4, 25.9", "500, 45, 40", "1000, 35.1, 59.4",
        "2000, 22.9, 75.3", "5000, 10.9, 88.6"})
    void deepOdds(int level, double bite, double core) {
        assertEquals(bite, AppleOdds.bite(level), 0.2);
        assertEquals(core, AppleOdds.core(level), 0.2);
    }

    @Test
    @DisplayName("the early levels are the drawn curves")
    void earlyLevelsUnchanged() {
        for (int level = 0; level <= 100; level++) {
            assertEquals(AppleTierCurve.BITE.at(level), AppleOdds.bite(level), "bite " + level);
            assertEquals(AppleTierCurve.CORE.at(level), AppleOdds.core(level), "core " + level);
        }
    }

    @Test
    @DisplayName("no jump where the formulas take over")
    void joinsSmoothly() {
        assertEquals(AppleOdds.bite(100), AppleOdds.bite(101), 0.5);
        assertEquals(AppleOdds.core(150), AppleOdds.core(151), 0.5);
    }

    @Test
    @DisplayName("past the curves Violet Cores rise at every level and plain apples never vanish")
    void endlessClimb() {
        for (int level = AppleOdds.CORE_CURVE_END + 1; level <= DEEP; level++) {
            assertTrue(AppleOdds.core(level) > AppleOdds.core(level - 1), "core " + level);
            assertTrue(AppleOdds.bite(level) + AppleOdds.core(level) < 100, "room at " + level);
        }
    }

    @Test
    @DisplayName("an apple is worth more on average at every deeper level")
    void worthAlwaysRises() {
        for (int level = AppleOdds.BITE_CURVE_END + 1; level <= DEEP; level++) {
            assertTrue(worth(level) > worth(level - 1), "level " + level);
        }
    }

    @Test
    @DisplayName("the draw stays in range at the deepest level the world can hold")
    void hugeLevels() {
        for (int level : new int[] {DEEP, 1_500_000, Integer.MAX_VALUE}) {
            int bite = CosmicAppleDrops.biteChance(level);
            int core = CosmicAppleDrops.coreChance(level);
            assertTrue(bite >= 0 && core > 0 && bite + core <= CosmicAppleDrops.ROLL_RANGE, level + ": " + bite + ", " + core);
        }
    }

    private static double worth(int level) {
        return 100 + (LikelyApples.BITE_POINTS - 1) * AppleOdds.bite(level)
            + (LikelyApples.CORE_POINTS - 1) * AppleOdds.core(level);
    }
}

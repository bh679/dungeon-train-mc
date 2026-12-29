package games.brennan.dungeontrain.trainperks;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LikelyApplesTest {

    /** The shipped settings: 20 carriages a level, one level of delay, groups of 3. */
    private static double points(int level) {
        return LikelyApples.pointsBy(level, 20, 1, 3);
    }

    @ParameterizedTest(name = "Diff-Level {0}: about {1} points")
    @CsvSource({"1, 2", "5, 6", "10, 11", "30, 35", "50, 66", "100, 174", "300, 983", "500, 2155"})
    void matchesTheDropCurves(int level, double expected) {
        assertEquals(expected, points(level), 1.5);
    }

    @Test
    @DisplayName("deeper is never fewer points")
    void rises() {
        for (int level = 1; level <= 200; level++) assertTrue(points(level) > points(level - 1), "level " + level);
    }

    @Test
    @DisplayName("a huge level stops counting at the cap")
    void capped() {
        assertEquals(points(LikelyApples.MAX_LEVEL), points(Integer.MAX_VALUE));
    }
}

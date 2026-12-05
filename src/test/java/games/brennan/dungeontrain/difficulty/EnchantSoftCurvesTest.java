package games.brennan.dungeontrain.difficulty;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tests for {@link EnchantSoftCurves}: vanilla up to the vanilla max, then always better, never maxed. */
final class EnchantSoftCurvesTest {

    private static final double EPS = 1e-4;
    private static final int TOP = 2000;

    @Test
    @DisplayName("protection is vanilla up to 20 points, then 0.2 * 20 / points")
    void protectionValues() {
        assertEquals(1.0, EnchantSoftCurves.protectionDamageTaken(0), EPS);
        assertEquals(0.6, EnchantSoftCurves.protectionDamageTaken(10), EPS);
        assertEquals(0.2, EnchantSoftCurves.protectionDamageTaken(20), EPS);
        assertEquals(0.16, EnchantSoftCurves.protectionDamageTaken(25), EPS);
        assertEquals(0.10, EnchantSoftCurves.protectionDamageTaken(40), EPS);
    }

    @Test
    @DisplayName("protection past the cap always blocks more and never blocks everything")
    void protectionNeverMaxes() {
        float previous = EnchantSoftCurves.protectionDamageTaken(20);
        for (int points = 21; points <= TOP; points++) {
            float taken = EnchantSoftCurves.protectionDamageTaken(points);
            assertTrue(taken < previous, "points " + points);
            assertTrue(taken > 0.0f, "points " + points);
            previous = taken;
        }
    }

    @Test
    @DisplayName("Lure up to III is vanilla subtraction")
    void lureVanillaUpToThree() {
        for (int lure = 0; lure <= 3; lure++) {
            int ticks = lure * 100;
            assertEquals(450 - ticks, EnchantSoftCurves.lureWait(450, ticks));
        }
    }

    @Test
    @DisplayName("Lure past III: a roll that bites at III bites sooner at every higher level, never at 0")
    void lureNeverBreaks() {
        for (int roll = 301; roll <= 600; roll++) {
            int previous = EnchantSoftCurves.lureWait(roll, 300);
            for (int level = 4; level <= 200; level++) {
                int wait = EnchantSoftCurves.lureWait(roll, level * 100);
                assertTrue(wait >= 1, "roll " + roll + " level " + level);
                assertTrue(wait <= previous, "roll " + roll + " level " + level);
                previous = wait;
            }
        }
        // Mean wait over the rolls that bite keeps falling.
        double previousMean = Double.MAX_VALUE;
        for (int level = 3; level <= 60; level++) {
            double sum = 0;
            for (int roll = 301; roll <= 600; roll++) sum += EnchantSoftCurves.lureWait(roll, level * 100);
            double mean = sum / 300;
            assertTrue(mean < previousMean, "level " + level);
            previousMean = mean;
        }
    }

    @Test
    @DisplayName("Lure past III still re-rolls the rolls vanilla III re-rolls")
    void lureKeepsReroll() {
        assertTrue(EnchantSoftCurves.lureWait(300, 600) <= 0);
        assertTrue(EnchantSoftCurves.lureWait(100, 1000) <= 0);
    }

    @Test
    @DisplayName("Flame burns 5 s per level")
    void flameBurns() {
        assertEquals(5.0f, EnchantSoftCurves.flameBurnSeconds(1), EPS);
        assertEquals(15.0f, EnchantSoftCurves.flameBurnSeconds(3), EPS);
        for (int level = 2; level <= 200; level++) {
            assertTrue(EnchantSoftCurves.flameBurnSeconds(level) > EnchantSoftCurves.flameBurnSeconds(level - 1));
        }
    }
}

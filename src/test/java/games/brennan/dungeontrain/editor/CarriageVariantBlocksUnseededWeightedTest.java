package games.brennan.dungeontrain.editor;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The unseeded weighted draw behind Settings → Place by Weight
 * ({@link CarriageVariantBlocks#pickIndexFromWeights(int[], Random)}).
 */
final class CarriageVariantBlocksUnseededWeightedTest {

    @Test
    @DisplayName("draws follow the weights (3:1)")
    void followsWeights() {
        Random random = new Random(42L);
        int[] counts = new int[2];
        int n = 40_000;
        for (int i = 0; i < n; i++) counts[CarriageVariantBlocks.pickIndexFromWeights(new int[] {3, 1}, random)]++;
        double share = counts[0] / (double) n;
        assertTrue(share > 0.73 && share < 0.77, "share of weight-3 entry was " + share);
    }

    @Test
    @DisplayName("every entry can be drawn, a single entry always is")
    void reachesEveryEntry() {
        Random random = new Random(7L);
        boolean[] seen = new boolean[4];
        for (int i = 0; i < 2_000; i++) seen[CarriageVariantBlocks.pickIndexFromWeights(new int[] {1, 1, 1, 1}, random)] = true;
        for (boolean b : seen) assertTrue(b);
        assertEquals(0, CarriageVariantBlocks.pickIndexFromWeights(new int[] {5}, random));
    }

    @Test
    @DisplayName("weights below 1 count as 1; empty weights rejected")
    void clampsAndRejects() {
        Random random = new Random(1L);
        boolean sawZeroEntry = false;
        for (int i = 0; i < 1_000; i++) {
            if (CarriageVariantBlocks.pickIndexFromWeights(new int[] {0, 1}, random) == 0) sawZeroEntry = true;
        }
        assertTrue(sawZeroEntry);
        assertThrows(IllegalArgumentException.class,
            () -> CarriageVariantBlocks.pickIndexFromWeights(new int[0], random));
    }
}

package games.brennan.dungeontrain.worldgen;

import games.brennan.dungeontrain.worldgen.feature.OverworldDecorationGuard;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Overworld water may not flow from outside the real-Nether core into it; everything else flows as vanilla. */
final class NetherCoreWaterBarrierTest {

    /** Nether band on, End band off (same fixture as OverworldDecorationGuardTest): core centre at x=370. */
    private static final WorldGenCycle NETHER_ONLY =
        new WorldGenCycle(0L, 100, 40, new int[] {1, 2, 4}, 0, 0, 50, 200, 0, 0, 0, 0, 0, 0, 0);

    private static final long SEED = 0xC0FFEEL;

    private static boolean core(int x, int z) {
        return OverworldDecorationGuard.isCoreColumn(NETHER_ONLY, SEED, false, x, z);
    }

    private static boolean crosses(int fx, int fz, int tx, int tz) {
        return NetherCoreWaterBarrier.crossesIntoCore(NETHER_ONLY, NETHER_ONLY, SEED, false, fx, fz, tx, tz);
    }

    @Test
    @DisplayName("refused exactly when water leaves a non-core column for a core column, on every side")
    void refusesOnlyTheCrossingIntoTheCore() {
        int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        boolean sawCrossing = false;
        for (int z = -96; z <= 96; z += 7) {
            for (int x = 100; x <= NETHER_ONLY.period(); x++) {
                for (int[] s : sides) {
                    int tx = x + s[0];
                    int tz = z + s[1];
                    boolean expected = !core(x, z) && core(tx, tz);
                    sawCrossing |= expected;
                    assertEquals(expected, crosses(x, z, tx, tz), "from " + x + "," + z + " to " + tx + "," + tz);
                }
            }
        }
        assertTrue(sawCrossing, "fixture has a core wall to cross");
    }

    @Test
    @DisplayName("water inside the core, out of it, and in the overworld gap all flow as vanilla")
    void otherSpreadsPass() {
        assertFalse(crosses(370, 0, 371, 0), "within the core");
        assertFalse(crosses(50, 0, 51, 0), "overworld gap");
        int x = 370;
        while (core(x, 0)) x--;                          // x is now the last non-core column before the core
        assertFalse(crosses(x + 1, 0, x, 0), "leaving the core");
        assertTrue(crosses(x, 0, x + 1, 0), "entering the core");
    }

    @Test
    @DisplayName("mayBeCore never rules out a core column")
    void prefilterIsSafe() {
        for (int z = -96; z <= 96; z += 11) {
            for (int x = 0; x <= NETHER_ONLY.period(); x++) {
                if (core(x, z)) assertTrue(NetherCoreWaterBarrier.mayBeCore(NETHER_ONLY, x), "x=" + x + " z=" + z);
            }
        }
        assertFalse(NetherCoreWaterBarrier.mayBeCore(NETHER_ONLY, 50), "overworld gap");
    }
}

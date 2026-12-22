package games.brennan.dungeontrain.worldgen;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link GravityRoll}: lap 2 on, gravity turns 1, 4, 16 times from the flip to the Reassembly's middle. */
final class GravityRollTest {

    private static final long START = 10_000L;
    private static final double EPS = 1e-9;

    private static CycleLayout layout() {
        List<String> warnings = new ArrayList<>();
        CycleLayout l = CycleLayout.parse("ow:1000, upside_down:2500:3000, ow:1000", CycleLayoutTest.FADES,
                CycleLayoutTest.eraDefaults(), t -> true, warnings::add);
        assertTrue(warnings.isEmpty(), warnings.toString());
        return l;
    }

    private static WorldGenCycle cycle(CycleLayout layout) {
        return new WorldGenCycle(START, 10_000, 40, new int[] {1, 2, 4, 8, 15}, 32, 0, 300, 5000,
                120, 500, 5000, 600, 5000, 600, 10_000, 8000, 1500, 5000, 0.3, 0.4, 12_000, 1500, 5000, 8000, 1500, 10_000, 0.08,
                CycleLayoutTest.eraDefaults(), layout, 0);
    }

    /** {first, last} world X of the rolling span on run {@code k}. */
    private static long[] span(WorldGenCycle c, CycleLayout l, int k) {
        int ud = l.firstIndexOf(CycleLayout.Type.UPSIDE_DOWN);
        long first = c.worldXOfBase(k, l.start(ud));
        long last = first;
        while (c.upsideDownRollFraction(last + 1) >= 0.0) last++;
        return new long[] {first, last};
    }

    @Test
    @DisplayName("turns: none on lap 1, then 1, 4, 16")
    void turns() {
        assertEquals(0.0, GravityRoll.turns(0));
        assertEquals(1.0, GravityRoll.turns(1));
        assertEquals(4.0, GravityRoll.turns(2));
        assertEquals(16.0, GravityRoll.turns(3));
    }

    @Test
    @DisplayName("gravity starts down, swings left, then points up")
    void direction() {
        double[] d0 = GravityRoll.direction(0.0);
        assertEquals(-1.0, d0[1], EPS);
        assertEquals(0.0, d0[2], EPS);
        double[] left = GravityRoll.direction(Math.PI / 2);
        assertEquals(0.0, left[1], EPS);
        assertEquals(-1.0, left[2], EPS);
        double[] up = GravityRoll.direction(Math.PI);
        assertEquals(1.0, up[1], EPS);
    }

    @Test
    @DisplayName("the span starts at the flip and ends at the Reassembly's middle, on whole turns, every lap")
    void spanEndsOnWholeTurns() {
        CycleLayout l = layout();
        WorldGenCycle c = cycle(l);
        for (int k = 1; k <= 3; k++) {
            long[] s = span(c, l, k);
            assertEquals(0.0, c.upsideDownRollFraction(s[0]), EPS, "run " + k + " starts at the flip");
            assertEquals(0.0, GravityRoll.angleAt(c, s[0]), EPS);
            double endFraction = c.upsideDownRollFraction(s[1] + 0.999);
            assertEquals(1.0, endFraction, 1e-3, "run " + k + " ends at the Reassembly's middle");
            double turnsDone = GravityRoll.angleAt(c, s[1] + 0.999) / (2 * Math.PI);
            assertEquals(GravityRoll.turns(k), turnsDone, GravityRoll.turns(k) * 1e-3);
            assertTrue(GravityRoll.activeAt(c, (int) s[0]));
            assertFalse(GravityRoll.activeAt(c, (int) s[0] - 1), "not before the flip");
            assertFalse(GravityRoll.activeAt(c, (int) s[1] + (1 << k) + 1), "not past the Reassembly's middle");
        }
        // lap 2 is halfway round (gravity up) halfway through
        long[] s1 = span(c, l, 1);
        double mid = (s1[0] + s1[1] + 1) / 2.0;
        assertEquals(Math.PI, GravityRoll.angleAt(c, mid), 0.01);
    }

    @Test
    @DisplayName("the angle moves smoothly within a 2^run-block base step")
    void smoothWithinBaseStep() {
        CycleLayout l = layout();
        WorldGenCycle c = cycle(l);
        long[] s = span(c, l, 3);
        long x = s[0] + 800;
        double a = GravityRoll.angleAt(c, x);
        double b = GravityRoll.angleAt(c, x + 1);
        double h = GravityRoll.angleAt(c, x + 0.5);
        assertTrue(b > a, "advances every block");
        assertEquals((a + b) / 2, h, 1e-9);
    }

    @Test
    @DisplayName("lap 1 is untouched: no roll, wind as before")
    void firstLapUntouched() {
        CycleLayout l = layout();
        WorldGenCycle c = cycle(l);
        long[] s = span(c, l, 0);
        for (long x = s[0]; x <= s[1]; x += 97) {
            assertFalse(GravityRoll.activeAt(c, (int) x));
            assertEquals(0.0, GravityRoll.angleAt(c, x));
            assertEquals(0.0, GravityRoll.windCut(c, (int) x));
        }
    }

    @Test
    @DisplayName("wind: off across the span, back over 150 blocks after it")
    void windCut() {
        CycleLayout l = layout();
        WorldGenCycle c = cycle(l);
        long[] s = span(c, l, 1);
        for (long x = s[0]; x <= s[1]; x += 113) assertEquals(1.0, GravityRoll.windCut(c, (int) x));
        assertEquals(1.0, GravityRoll.windCut(c, (int) s[1]));
        double soon = GravityRoll.windCut(c, (int) s[1] + 40);
        assertTrue(soon > 0.0 && soon < 1.0, "fading back: " + soon);
        assertEquals(0.0, GravityRoll.windCut(c, (int) s[1] + 200));
        assertEquals(0.0, GravityRoll.windCut(c, (int) s[0] - 10));
    }
}

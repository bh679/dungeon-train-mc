package games.brennan.dungeontrain.perks.effects.knight;

import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Knight perks' pure maths: {@link KnightPerks}. */
class KnightPerksTest {

    private static final int N = 200_000;

    private static double meanSteps(int percent, long seed) {
        RandomSource random = RandomSource.create(seed);
        long total = 0;
        for (int i = 0; i < N; i++) total += KnightPerks.rollSteps(percent, random);
        return total / (double) N;
    }

    @Test
    void overflowStepsAreGuaranteedPlusRemainderChance() {
        RandomSource random = RandomSource.create(1L);
        for (int i = 0; i < 1000; i++) {
            assertEquals(0, KnightPerks.rollSteps(0, random));
            assertEquals(1, KnightPerks.rollSteps(100, random));
            assertEquals(2, KnightPerks.rollSteps(200, random));
            int s = KnightPerks.rollSteps(150, random);
            assertTrue(s == 1 || s == 2);
        }
        assertEquals(0.25, meanSteps(25, 7L), 0.01);
        assertEquals(1.05, meanSteps(105, 8L), 0.01);
    }

    @Test
    void critsClimbFourPercentPerRankUncapped() {
        assertEquals(0, KnightPerks.critPercent(0));
        assertEquals(4, KnightPerks.critPercent(1));
        assertEquals(100, KnightPerks.critPercent(25));
        assertEquals(404, KnightPerks.critPercent(101));
        assertEquals(0, KnightPerks.critPercent(-3));
    }

    @Test
    void critMultiplierSteps() {
        assertEquals(1f, KnightPerks.critMultiplier(0));
        assertEquals(1.5f, KnightPerks.critMultiplier(1));
        assertEquals(2f, KnightPerks.critMultiplier(2));
        assertEquals(2.5f, KnightPerks.critMultiplier(3));
    }

    @Test
    void critRollAtKeyRanks() {
        RandomSource random = RandomSource.create(42L);
        for (int i = 0; i < 1000; i++) {
            assertEquals(1f, KnightPerks.rollCritMultiplier(0, random));
            assertEquals(1.5f, KnightPerks.rollCritMultiplier(100, random));
            float m = KnightPerks.rollCritMultiplier(101, random);
            assertTrue(m == 1.5f || m == 2f);
        }
    }

    @Test
    void killBuffDurationAndLevel() {
        assertEquals(0, KnightPerks.strengthDurationTicks(0));
        assertEquals(60, KnightPerks.strengthDurationTicks(1));   // 3 s, Strength I
        assertEquals(90, KnightPerks.strengthDurationTicks(2));   // 4.5 s (+1.5)
        assertEquals(105, KnightPerks.strengthDurationTicks(3));  // 5.25 s (+0.75)
        assertEquals(120, KnightPerks.strengthDurationTicks(10)); // ~6 s, last rank of Strength I
        assertEquals(0, KnightPerks.strengthAmplifier(10));
        assertEquals(1, KnightPerks.strengthAmplifier(11));       // Strength II
        assertEquals(60, KnightPerks.strengthDurationTicks(11));  // back to 3 s
        assertEquals(90, KnightPerks.strengthDurationTicks(12));
        assertEquals(2, KnightPerks.strengthAmplifier(21));       // Strength III
        assertEquals(60, KnightPerks.strengthDurationTicks(21));
    }

    @Test
    void strengthRefreshRules() {
        assertTrue(KnightPerks.shouldRefreshStrength(-1, 0, 0, 40));
        assertTrue(KnightPerks.shouldRefreshStrength(0, 30, 0, 40));
        assertFalse(KnightPerks.shouldRefreshStrength(0, 100, 0, 40));
        assertTrue(KnightPerks.shouldRefreshStrength(0, 100, 1, 20));
        assertFalse(KnightPerks.shouldRefreshStrength(2, 10, 1, 200));
        assertFalse(KnightPerks.shouldRefreshStrength(-1, 0, 0, 0));
    }

    @Test
    void vampirismChanceClimbsAndOverflows() {
        assertEquals(0, KnightPerks.vampirismPercent(0));
        assertEquals(15, KnightPerks.vampirismPercent(1));
        assertEquals(30, KnightPerks.vampirismPercent(2));
        assertEquals(60, KnightPerks.vampirismPercent(4));
        assertEquals(105, KnightPerks.vampirismPercent(7));
        assertEquals(150, KnightPerks.vampirismPercent(10));
        assertEquals(210, KnightPerks.vampirismPercent(14));
        RandomSource random = RandomSource.create(3L);
        int extra = 0;
        for (int i = 0; i < 1000; i++) {
            assertTrue(KnightPerks.rollVampirismHeal(7, random) >= 1f, "7 points: always at least half a heart");
            assertTrue(KnightPerks.rollVampirismHeal(14, random) >= 2f, "14 points: always at least a whole heart");
            assertEquals(3f, KnightPerks.rollVampirismHeal(20, random), "20 points: always a heart and a half");
            float eight = KnightPerks.rollVampirismHeal(8, random);
            assertTrue(eight == 1f || eight == 2f, "8 points: half a heart, sometimes one more");
            if (eight == 2f) extra++;
            assertFalse(KnightPerks.rollVampirismHeal(0, random) > 0f);
        }
        assertTrue(extra > 120 && extra < 280, "8 points: about 20% roll the extra half heart, got " + extra);
    }
}

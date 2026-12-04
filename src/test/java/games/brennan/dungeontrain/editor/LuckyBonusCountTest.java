package games.brennan.dungeontrain.editor;

import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Locks in the Luck and Bad Luck rules for lucky chests and vases: the chest bonus per Luck level
 * ({@link LuckyBonusRoller#bonusCountFor}), what Bad Luck crumbles ({@link LuckyBonusRoller#crumbleCountFor}),
 * and the vase's quarter-item-per-level bonus ({@link LuckyBonusRoller#vaseBonusFor}) and crumble
 * ({@link LuckyBonusRoller#vaseCrumbles}). The rolls themselves ({@code preRoll}) need the item registry and
 * are covered by the Gate 2 in-game flow.
 */
final class LuckyBonusCountTest {

    private static final int SAMPLES = 4000;

    private static Set<Integer> sample(float luck) {
        RandomSource random = RandomSource.create(1234L);
        Set<Integer> seen = new TreeSet<>();
        for (int i = 0; i < SAMPLES; i++) seen.add(LuckyBonusRoller.bonusCountFor(luck, random));
        return seen;
    }

    private static Set<Integer> range(int min, int max) {
        Set<Integer> out = new TreeSet<>();
        for (int i = min; i <= max; i++) out.add(i);
        return out;
    }

    @Test
    @DisplayName("Luck levels: floor of the luck, capped at V; Bad Luck is negative, capped at II")
    void levels() {
        assertEquals(0, LuckyBonusRoller.levelOf(0f));
        assertEquals(0, LuckyBonusRoller.levelOf(0.5f));
        assertEquals(0, LuckyBonusRoller.levelOf(-0.5f));
        assertEquals(1, LuckyBonusRoller.levelOf(1f));
        assertEquals(2, LuckyBonusRoller.levelOf(2.9f));
        assertEquals(5, LuckyBonusRoller.levelOf(5f));
        assertEquals(5, LuckyBonusRoller.levelOf(40f));
        assertEquals(-1, LuckyBonusRoller.levelOf(-1f));
        assertEquals(-2, LuckyBonusRoller.levelOf(-2f));
        assertEquals(-2, LuckyBonusRoller.levelOf(-9f));
    }

    @Test
    @DisplayName("no luck, or Bad Luck, never adds a chest bonus")
    void noLuck_zero() {
        assertEquals(Set.of(0), sample(0f));
        assertEquals(Set.of(0), sample(-1f));
    }

    @Test
    @DisplayName("chest bonus per level reaches every value: I 3-7, II 5-10, III 8-13, IV 11-16, V+ 14-20")
    void chestRanges() {
        assertEquals(range(3, 7), sample(1f));
        assertEquals(range(5, 10), sample(2f));
        assertEquals(range(8, 13), sample(3f));
        assertEquals(range(11, 16), sample(4f));
        assertEquals(range(14, 20), sample(5f));
        assertEquals(range(14, 20), sample(12f));
    }

    @Test
    @DisplayName("the chest bonus never exceeds the baked candidate count")
    void neverAboveMax() {
        assertEquals(20, LuckyBonusRoller.MAX_LUCKY_BONUS);
        RandomSource random = RandomSource.create(99L);
        for (int i = 0; i < SAMPLES; i++) {
            assertTrue(LuckyBonusRoller.bonusCountFor(100f, random) <= LuckyBonusRoller.MAX_LUCKY_BONUS);
        }
    }

    private static Set<Integer> crumbleSample(float luck, int items) {
        RandomSource random = RandomSource.create(555L);
        Set<Integer> seen = new HashSet<>();
        for (int i = 0; i < SAMPLES; i++) seen.add(LuckyBonusRoller.crumbleCountFor(luck, items, random));
        return seen;
    }

    @Test
    @DisplayName("Bad Luck crumbles chest items: I 1-3, II and worse 3-6; none without Bad Luck")
    void crumbleRanges() {
        assertEquals(Set.of(0), crumbleSample(0f, 20));
        assertEquals(Set.of(0), crumbleSample(3f, 20));
        assertEquals(range(1, 3), new TreeSet<>(crumbleSample(-1f, 20)));
        assertEquals(range(3, 6), new TreeSet<>(crumbleSample(-2f, 20)));
        assertEquals(range(3, 6), new TreeSet<>(crumbleSample(-7f, 20)));
    }

    @Test
    @DisplayName("Bad Luck never empties a chest: at least one item always stays")
    void crumbleKeepsOne() {
        assertEquals(Set.of(0), crumbleSample(-2f, 0));
        assertEquals(Set.of(0), crumbleSample(-2f, 1));
        assertEquals(Set.of(1), crumbleSample(-2f, 2));
        for (int items = 1; items <= 8; items++) {
            for (int lost : crumbleSample(-2f, items)) assertTrue(lost <= items - 1, items + " items, lost " + lost);
        }
    }

    /** Average vase bonus items over {@link #SAMPLES} breaks, checking each is within 0..max. */
    private static double vaseMean(float luck, int max) {
        RandomSource random = RandomSource.create(4321L);
        long sum = 0;
        for (int i = 0; i < SAMPLES; i++) {
            int n = LuckyBonusRoller.vaseBonusFor(luck, random);
            assertTrue(n >= 0 && n <= max, "luck " + luck + " vase bonus " + n);
            sum += n;
        }
        return sum / (double) SAMPLES;
    }

    @Test
    @DisplayName("vase: a quarter item per level: I 0.5, II 0.75, III 1, IV 1.25, V+ 1.5; nothing without Luck")
    void vaseQuarters() {
        assertEquals(0.0, vaseMean(0f, 0));
        assertEquals(0.0, vaseMean(-2f, 0));
        assertEquals(0.5, vaseMean(1f, 1), 0.04);
        assertEquals(0.75, vaseMean(2f, 1), 0.04);
        assertEquals(1.0, vaseMean(3f, 1), 0.0);
        assertEquals(1.25, vaseMean(4f, 2), 0.04);
        assertEquals(1.5, vaseMean(5f, 2), 0.04);
        assertEquals(1.5, vaseMean(30f, 2), 0.04);
        assertTrue(LuckyBonusRoller.VASE_BONUS >= 2, "vases bake enough candidates for Luck V");
    }

    @Test
    @DisplayName("vase crumble: never without Bad Luck, half the time at I, always at II and worse")
    void vaseCrumble() {
        RandomSource random = RandomSource.create(8L);
        int hits = 0;
        for (int i = 0; i < SAMPLES; i++) {
            assertFalse(LuckyBonusRoller.vaseCrumbles(0f, random));
            assertFalse(LuckyBonusRoller.vaseCrumbles(4f, random));
            assertTrue(LuckyBonusRoller.vaseCrumbles(-2f, random));
            if (LuckyBonusRoller.vaseCrumbles(-1f, random)) hits++;
        }
        double rate = hits / (double) SAMPLES;
        assertTrue(rate > 0.45 && rate < 0.55, "Bad Luck I crumble rate " + rate);
    }
}

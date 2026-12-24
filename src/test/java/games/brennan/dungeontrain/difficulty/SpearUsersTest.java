package games.brennan.dungeontrain.difficulty;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpearUsersTest {

    private static boolean isSpear(DifficultyTier.WeightedItem w) {
        return w.item().getPath().endsWith("_spear");
    }

    @Test
    void dropsEverySpearAndKeepsEverythingElseAsItWas() {
        for (int level = 1; level <= 80; level++) {
            List<DifficultyTier.WeightedItem> pool = ProceduralTiers.tierFor(level).weapon().mainhand();
            assertTrue(pool.stream().anyMatch(SpearUsersTest::isSpear), "no spears to drop at level " + level);
            assertEquals(pool.stream().filter(w -> !isSpear(w)).toList(), SpearUsers.withoutSpears(pool), "level " + level);
        }
    }

    @Test
    void aMobThatCannotChargeStillHasWeaponsAtEveryLevel() {
        for (int level = 1; level <= 80; level++) {
            List<DifficultyTier.WeightedItem> left =
                    SpearUsers.withoutSpears(ProceduralTiers.tierFor(level).weapon().mainhand());
            assertFalse(left.isEmpty(), "level " + level);
            assertTrue(left.stream().anyMatch(w -> w.item().getPath().endsWith("_sword")), "level " + level);
        }
    }

    private static List<DifficultyTier.WeightedItem> babyPool(int level) {
        return SpearUsers.withSpearShare(ProceduralTiers.tierFor(level).weapon().mainhand(),
                SpearUsers.babyZombieSpearShare(level));
    }

    private static double spearFraction(List<DifficultyTier.WeightedItem> pool) {
        int total = pool.stream().mapToInt(DifficultyTier.WeightedItem::weight).sum();
        return pool.stream().filter(SpearUsersTest::isSpear)
                .mapToInt(DifficultyTier.WeightedItem::weight).sum() / (double) total;
    }

    @Test
    void babyZombiesHoldNoSpearsBeforeTheirStartLevel() {
        for (int level = 1; level < SpearUsers.BABY_ZOMBIE_SPEAR_START_LEVEL; level++) {
            assertTrue(babyPool(level).stream().noneMatch(SpearUsersTest::isSpear), "level " + level);
        }
    }

    @Test
    void babyZombieSpearsClimbEveryLevelToLevel250EverMoreGently() {
        for (int level = SpearUsers.BABY_ZOMBIE_SPEAR_START_LEVEL + 1; level < 250; level++) {
            double thisStep = SpearUsers.babyZombieSpearShare(level) - SpearUsers.babyZombieSpearShare(level - 1);
            double nextStep = SpearUsers.babyZombieSpearFraction(level + 1) - SpearUsers.babyZombieSpearFraction(level);
            double lastStep = SpearUsers.babyZombieSpearFraction(level) - SpearUsers.babyZombieSpearFraction(level - 1);
            assertTrue(thisStep > 0, "level " + level);
            assertTrue(nextStep > 0 && nextStep < lastStep, "level " + level);
        }
    }

    @Test
    void babyZombieSpearsMatchAdultsFromLevel250AndNeverPassThem() {
        assertTrue(SpearUsers.babyZombieSpearShare(240) < 0.99);
        for (int level : new int[]{250, 300, 500, 100_000}) {
            assertEquals(1.0, SpearUsers.babyZombieSpearShare(level), 0.005, "level " + level);
            assertTrue(SpearUsers.babyZombieSpearShare(level) <= 1.0, "level " + level);
            assertEquals(ProceduralTiers.tierFor(level).weapon().mainhand(), babyPool(level), "level " + level);
        }
    }

    @Test
    void babyZombieSpearFractionsMatchTheIntendedCurve() {
        assertEquals(0.02, spearFraction(babyPool(10)), 0.005);
        assertEquals(0.09, spearFraction(babyPool(20)), 0.01);
        assertEquals(0.13, spearFraction(babyPool(30)), 0.01);
        assertEquals(0.18, spearFraction(babyPool(50)), 0.01);
        assertEquals(0.25, spearFraction(babyPool(100)), 0.01);
        assertEquals(0.31, spearFraction(babyPool(200)), 0.01);
        assertEquals(0.33, spearFraction(babyPool(250)), 0.01);
    }

    @Test
    void babyZombiesKeepEveryOtherWeapon() {
        for (int level = 1; level <= 80; level++) {
            assertEquals(SpearUsers.withoutSpears(ProceduralTiers.tierFor(level).weapon().mainhand()),
                    SpearUsers.withoutSpears(babyPool(level)), "level " + level);
        }
    }
}

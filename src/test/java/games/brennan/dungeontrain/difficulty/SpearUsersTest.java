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
}

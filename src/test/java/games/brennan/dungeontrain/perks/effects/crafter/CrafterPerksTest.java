package games.brennan.dungeontrain.perks.effects.crafter;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure numbers behind the Crafter perks; no registry or ItemStack needed. */
class CrafterPerksTest {

    @Test
    @DisplayName("Enchant Cost: one level less per rank, floor 1, zero stays zero")
    void reducedCost() {
        assertEquals(30, CrafterPerks.reducedCost(30, 0));
        assertEquals(29, CrafterPerks.reducedCost(30, 1));
        assertEquals(28, CrafterPerks.reducedCost(30, 2));
        assertEquals(1, CrafterPerks.reducedCost(2, 5));
        assertEquals(1, CrafterPerks.reducedCost(1, 1));
        assertEquals(0, CrafterPerks.reducedCost(0, 3));
        assertEquals(-1, CrafterPerks.reducedCost(-1, 3));
    }

    @Test
    @DisplayName("Enchant Cost: Too Expensive lifts only when the discount brings a 40+ price under 40")
    void liftsTooExpensive() {
        assertTrue(CrafterPerks.liftsTooExpensive(41, 2));    // 41 -> 39
        assertTrue(CrafterPerks.liftsTooExpensive(40, 1));    // 40 -> 39
        assertFalse(CrafterPerks.liftsTooExpensive(45, 2));   // 45 -> 43, still Too Expensive
        assertFalse(CrafterPerks.liftsTooExpensive(41, 1));   // 41 -> 40, still at the cap
        assertFalse(CrafterPerks.liftsTooExpensive(39, 2));   // under the cap: ordinary combine
        assertFalse(CrafterPerks.liftsTooExpensive(41, 0));   // no perk
        assertFalse(CrafterPerks.liftsTooExpensive(0, 3));    // no result
    }

    @Test
    @DisplayName("Eating Speed: 80% at rank 1, each rank keeps 88% of the last, no floor, never below one tick")
    void eatTicks() {
        assertEquals(200, CrafterPerks.eatTicks(200, 0));
        assertEquals(160, CrafterPerks.eatTicks(200, 1));
        assertEquals(141, CrafterPerks.eatTicks(200, 2));  // 70.4%
        assertEquals(124, CrafterPerks.eatTicks(200, 3));  // 62%
        assertEquals(50, CrafterPerks.eatTicks(200, 10), 1); // about 25%
        assertTrue(CrafterPerks.eatTicks(200, 20) < CrafterPerks.eatTicks(200, 10), "keeps shrinking");
        assertEquals(1, CrafterPerks.eatTicks(1, 3));
        assertEquals(0, CrafterPerks.eatTicks(0, 3));
        for (int r = 2; r < 60; r++) assertTrue(CrafterPerks.eatShare(r) < CrafterPerks.eatShare(r - 1));
        assertTrue(CrafterPerks.eatShare(200) > 0);
    }

    @Test
    @DisplayName("Cooking Time: 80% at rank 1, each rank keeps 88% of the last, no floor, never below one tick")
    void cookTicks() {
        assertEquals(200, CrafterPerks.cookTicks(200, 0));
        assertEquals(160, CrafterPerks.cookTicks(200, 1));
        assertEquals(141, CrafterPerks.cookTicks(200, 2));
        assertEquals(124, CrafterPerks.cookTicks(200, 3));
        assertEquals(50, CrafterPerks.cookTicks(200, 10), 1);
        assertTrue(CrafterPerks.cookTicks(200, 20) < CrafterPerks.cookTicks(200, 10), "keeps shrinking");
        assertEquals(1, CrafterPerks.cookTicks(1, 3));
        assertEquals(0, CrafterPerks.cookTicks(0, 3));
        for (int r = 2; r < 60; r++) assertTrue(CrafterPerks.cookShare(r) < CrafterPerks.cookShare(r - 1));
        assertTrue(CrafterPerks.cookShare(200) > 0);
    }

    @Test
    @DisplayName("Enchant Max in the anvil: cap is vanilla + bonus, never below what an input carries")
    void anvilLevelCap() {
        assertEquals(5, CrafterPerks.anvilLevelCap(5, 0, 0));
        assertEquals(6, CrafterPerks.anvilLevelCap(5, 0, 6));   // no perk, VI survives
        assertEquals(7, CrafterPerks.anvilLevelCap(5, 2, 6));
        assertEquals(8, CrafterPerks.anvilLevelCap(5, 1, 8));
    }

    @Test
    @DisplayName("Enchant Max/Bonus: level +L takes L points, each opening a 1/L share of the groups")
    void groupBonus() {
        // Groups in order: Protection, Efficiency, Luck, Movement, Ranged, Knockback, Unbreaking,
        // Melee, Thorns, Tridents, Fire. Each row is Brennan's design table, points 1 to 10.
        int[][] expected = {
            {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},   // 1: everything +1
            {2, 2, 2, 2, 2, 1, 1, 1, 1, 1, 1},   // 2: half +2 (Prot, Eff, Luck, Movement, Ranged)
            {2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2},   // 3: everything +2
            {3, 3, 3, 2, 2, 2, 2, 2, 2, 2, 2},   // 4: a third +3 (Prot, Eff, Luck)
            {3, 3, 3, 3, 3, 3, 3, 2, 2, 2, 2},   // 5: + Movement, Ranged, Knockback, Unbreaking
            {3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3},   // 6: everything +3
            {4, 4, 3, 3, 3, 3, 3, 3, 3, 3, 3},   // 7: a quarter +4
            {4, 4, 4, 4, 4, 3, 3, 3, 3, 3, 3},   // 8
            {4, 4, 4, 4, 4, 4, 4, 4, 3, 3, 3},   // 9
            {4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4},   // 10: everything +4
        };
        assertEquals(11, CrafterPerks.GROUPS);
        for (int g = 0; g < CrafterPerks.GROUPS; g++) assertEquals(0, CrafterPerks.groupBonus(0, g));
        assertEquals(0, CrafterPerks.groupBonus(5, -1), "an enchantment in no group never moves");
        for (int rank = 1; rank <= expected.length; rank++) {
            for (int g = 0; g < CrafterPerks.GROUPS; g++) {
                assertEquals(expected[rank - 1][g], CrafterPerks.groupBonus(rank, g), "rank " + rank + " group " + g);
            }
        }
        int[] top = {0, 1, 2, 2, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 5, 6};
        for (int rank = 0; rank < top.length; rank++) assertEquals(top[rank], CrafterPerks.topLevel(rank), "top " + rank);
        assertEquals(0, CrafterPerks.groupsAtTop(0));
        assertEquals(11, CrafterPerks.groupsAtTop(1));
        assertEquals(5, CrafterPerks.groupsAtTop(2));
        assertEquals(2, CrafterPerks.groupsAtTop(11), "fifths at +5: 11/5 rounds down to 2");
        assertEquals(11, CrafterPerks.groupsAtTop(15));
        assertEquals(45, CrafterPerks.topLevel(1035), "level 45 finishes at 45*46/2 points");
        assertEquals(46, CrafterPerks.topLevel(1036));
        for (int rank = 1; rank < 2000; rank++) {
            assertTrue(CrafterPerks.groupsAtTop(rank) >= 1 && CrafterPerks.groupsAtTop(rank) <= CrafterPerks.GROUPS);
            for (int g = 0; g < CrafterPerks.GROUPS; g++) {
                assertTrue(CrafterPerks.groupBonus(rank, g) >= CrafterPerks.groupBonus(rank - 1, g), "never drops");
            }
        }
    }

    @Test
    @DisplayName("Re-enchant: 1 + rank / 5 re-enchants per item, none at rank 0")
    void reenchantsPerItem() {
        int[] expected = {0, 1, 1, 1, 1, 2, 2, 2, 2, 2, 3, 3, 3, 3, 3, 4};
        for (int rank = 0; rank < expected.length; rank++) {
            assertEquals(expected[rank], CrafterPerks.reenchantsAllowed(rank), "rank " + rank);
        }
        assertFalse(CrafterPerks.allowsReenchant(0, 0));
        assertTrue(CrafterPerks.allowsReenchant(1, 0));
        assertFalse(CrafterPerks.allowsReenchant(4, 1));
        assertTrue(CrafterPerks.allowsReenchant(5, 1));
        assertFalse(CrafterPerks.allowsReenchant(5, 2));
    }

    @Test
    @DisplayName("Re-enchant: extra cost +100%, x0.9 on every point that adds no re-enchant")
    void reenchantExtraCost() {
        long[] expected = {0, 100, 90, 81, 73, 73, 66, 59, 53, 48, 48, 43};
        for (int rank = 0; rank < expected.length; rank++) {
            assertEquals(expected[rank], Math.round(CrafterPerks.reenchantExtra(rank) * 100.0), "rank " + rank);
        }
        for (int rank = 2; rank < 60; rank++) {
            double now = CrafterPerks.reenchantExtra(rank);
            assertTrue(now > 0.0, "never reaches 0");
            assertTrue(now <= CrafterPerks.reenchantExtra(rank - 1), "never rises");
        }
    }

    @Test
    @DisplayName("Re-enchant cost: rounds up, 0 stays 0, rank 0 is the fresh price")
    void reenchantCost() {
        assertEquals(16, CrafterPerks.reenchantCost(8, 1));
        assertEquals(60, CrafterPerks.reenchantCost(30, 1));
        assertEquals(19, CrafterPerks.reenchantCost(10, 2));
        assertEquals(0, CrafterPerks.reenchantCost(0, 3));
        assertEquals(7, CrafterPerks.reenchantCost(7, 0));
        assertEquals(2, CrafterPerks.reenchantCost(1, 40));
    }

    @Test
    @DisplayName("Re-enchant filter: rolled candidates that clash with an existing enchantment are dropped")
    void compatibleWithExisting() {

        List<String> rolled = List.of("smite", "unbreaking", "sharpness");
        Set<String> existing = Set.of("sharpness");
        List<String> kept = CrafterPerks.compatibleWithExisting(rolled, existing,
            (candidate, have) -> !(candidate.equals("smite") && have.equals("sharpness")) && !candidate.equals(have));
        assertEquals(List.of("unbreaking"), kept);

        assertEquals(rolled, CrafterPerks.compatibleWithExisting(rolled, Set.of(), (a, b) -> false));
        assertEquals(List.of(), CrafterPerks.compatibleWithExisting(null, existing, (a, b) -> true));
    }
}

package games.brennan.dungeontrain.perks;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class PerkRankCostTest {

    private static int total(int ranks) {
        return PerkRankCost.totalCost(ranks);
    }

    @Test
    @DisplayName("runs at each price shrink 10, 9, 8 … 1")
    void shrinkingRuns() {
        assertEquals(1, PerkRankCost.nextCost(0));
        assertEquals(1, PerkRankCost.nextCost(9));
        assertEquals(2, PerkRankCost.nextCost(10));
        assertEquals(2, PerkRankCost.nextCost(18));
        assertEquals(3, PerkRankCost.nextCost(19));
        assertEquals(8, PerkRankCost.nextCost(49));
        assertEquals(9, PerkRankCost.nextCost(52));
        assertEquals(10, PerkRankCost.nextCost(54));
    }

    @Test
    @DisplayName("after the runs each rank costs one more than the last")
    void onePerRankAfterRuns() {
        assertEquals(11, PerkRankCost.nextCost(55));
        assertEquals(12, PerkRankCost.nextCost(56));
        assertEquals(13, PerkRankCost.nextCost(57));
        assertEquals(14, PerkRankCost.nextCost(58));
        assertEquals(25, PerkRankCost.nextCost(69));
    }

    @Test
    @DisplayName("totals match the agreed curve")
    void totals() {
        assertEquals(0, total(0));
        assertEquals(10, total(10));
        assertEquals(12, total(11));
        assertEquals(31, total(20));
        assertEquals(176, total(50));
        assertEquals(220, total(55));
        assertEquals(490, total(70), "220 + 11 to 25");
    }

    @Test
    @DisplayName("the refund for one more rank is that rank's price")
    void totalStepsByNextCost() {
        for (int n = 0; n < 80; n++) {
            assertEquals(PerkRankCost.nextCost(n), total(n + 1) - total(n));
        }
    }

    @Test
    @DisplayName("never overflows on absurd counts")
    void clamps() {
        assertEquals(Integer.MAX_VALUE - 44, PerkRankCost.nextCost(Integer.MAX_VALUE), "10 + (MAX - 54), no wrap");
    }
}

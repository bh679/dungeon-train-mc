package games.brennan.dungeontrain.perks.effects.trader;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class VillageHeroTest {

    @Test
    void discountStartsAtTenPercentAndCurves() {
        assertEquals(0.0, VillageHero.discount(0));
        assertEquals(0.100, VillageHero.discount(1), 5e-4);
        assertEquals(0.128, VillageHero.discount(2), 5e-4);
        assertEquals(0.155, VillageHero.discount(3), 5e-4);
        assertEquals(0.205, VillageHero.discount(5), 5e-4);
        assertEquals(0.315, VillageHero.discount(10), 5e-4);
        assertEquals(0.478, VillageHero.discount(20), 5e-4);
        assertEquals(0.705, VillageHero.discount(50), 5e-4);
        assertEquals(0.788, VillageHero.discount(100), 5e-4);
    }

    @Test
    void discountAlwaysRisesAndStaysUnderEightyPercent() {
        for (int r = 1; r <= 300; r++) {
            assertTrue(VillageHero.discount(r + 1) > VillageHero.discount(r), "rank " + r);
            assertTrue(VillageHero.discount(r) < VillageHero.DISCOUNT_LIMIT, "rank " + r);
        }
    }

    @Test
    void oneTradePerPoint() {
        assertEquals(0, VillageHero.tradesCovered(0));
        assertEquals(1, VillageHero.tradesCovered(1));
        assertEquals(7, VillageHero.tradesCovered(7));
    }

    @Test
    void emeraldsOffRoundDownButAlwaysAtLeastOne() {
        assertEquals(1, VillageHero.emeraldsOff(5, 0.10));
        assertEquals(2, VillageHero.emeraldsOff(20, 0.10));
        assertEquals(3, VillageHero.emeraldsOff(20, 0.175));
        assertEquals(32, VillageHero.emeraldsOff(64, 0.50));
        assertEquals(0, VillageHero.emeraldsOff(10, 0.0));
    }
}

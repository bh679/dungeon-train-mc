package games.brennan.dungeontrain.perks.effects.trader;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class VillageHeroTest {

    @Test
    void discountFollowsBrennansLadderThenClimbsAPercentAPoint() {
        assertEquals(0.0, VillageHero.discount(0));
        assertEquals(0.10, VillageHero.discount(1), 1e-9);
        assertEquals(0.15, VillageHero.discount(2), 1e-9);
        assertEquals(0.175, VillageHero.discount(3), 1e-9);
        assertEquals(0.195, VillageHero.discount(4), 1e-9);
        assertEquals(0.21, VillageHero.discount(5), 1e-9);
        assertEquals(0.22, VillageHero.discount(6), 1e-9);
        assertEquals(0.26, VillageHero.discount(10), 1e-9);
    }

    @Test
    void discountStopsAtHalf() {
        assertEquals(0.50, VillageHero.discount(34), 1e-9);
        assertEquals(0.50, VillageHero.discount(500), 1e-9);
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

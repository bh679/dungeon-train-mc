package games.brennan.dungeontrain.compat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link VillagerFee}: the villager's cut grows with the price, and only above the flat range. */
class VillagerFeeTest {

    private static final int EMERALD = VillagerFee.UNITS_PER_EMERALD;
    private static final int FLAT = VillagerFee.FLAT_UP_TO_EMERALDS * EMERALD;
    /** GearValueProvider's clamp (1,000,000 sixteenths) in Trade Everything's units. */
    private static final int DEAREST = 16_000_000;

    /** Emeralds paid, rounded down, before the emerald-block rounding. */
    private static int paid(int worthEmeralds) {
        return (int) Math.floor(
            VillagerFee.countedUnits(worthEmeralds * EMERALD) * TradeEverythingBridge.PAYOUT_MARGIN / EMERALD);
    }

    @Test
    @DisplayName("up to the flat range nothing changes")
    void cheapItemsKeepTheirPrice() {
        for (int units = 0; units <= FLAT; units++) assertEquals(units, VillagerFee.countedUnits(units));
    }

    @ParameterizedTest
    @CsvSource({"80,60", "160,90", "320,137", "490,177", "640,208", "1000,273", "2000,413"})
    @DisplayName("the agreed payouts")
    void agreedPayouts(int worth, int emeralds) {
        assertEquals(emeralds, paid(worth));
    }

    @Test
    @DisplayName("a dearer item always pays more, and the cut always grows")
    void payoutAndCutBothRise() {
        for (int worth = VillagerFee.FLAT_UP_TO_EMERALDS; worth < DEAREST / EMERALD; worth++) {
            int counted = VillagerFee.countedUnits(worth * EMERALD);
            int next = VillagerFee.countedUnits((worth + 1) * EMERALD);
            assertTrue(next > counted, "payout at " + worth);
            assertTrue((double) next / (worth + 1) < (double) counted / worth, "cut at " + worth);
        }
    }

    @Test
    @DisplayName("hand-set key and apple payouts stay exact")
    void handSetPayoutsAreUntouched() {
        TradeEverythingBridge.KEY_PAYOUT_EMERALDS.values().forEach(VillagerFeeTest::assertExact);
        TradeEverythingBridge.APPLE_PAYOUT_EMERALDS.values().forEach(VillagerFeeTest::assertExact);
    }

    private static void assertExact(int emeralds) {
        int value = TradeEverythingBridge.payoutTo256ths(emeralds);
        assertEquals(value, VillagerFee.countedUnits(value), emeralds + " emeralds");
    }

    @Test
    @DisplayName("never pays more than the price villagers sell the same gear for")
    void neverAboveTheResaleFloor() {
        for (int worth = 1; worth < DEAREST / EMERALD; worth += 7) {
            assertTrue(paid(worth) <= GearResaleFloor.floorEmeralds(worth, TradeEverythingBridge.PAYOUT_MARGIN),
                "worth " + worth);
        }
    }
}

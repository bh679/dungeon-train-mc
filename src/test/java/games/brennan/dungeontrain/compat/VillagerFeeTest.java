package games.brennan.dungeontrain.compat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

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
    @CsvSource({"64,48", "128,72", "256,110", "490,162", "512,167", "1000,249", "2000,378"})
    @DisplayName("the agreed payouts")
    void agreedPayouts(int worth, int emeralds) {
        assertEquals(emeralds, paid(worth));
    }

    @Test
    @DisplayName("every extra emerald of value pays more, and the cut always grows")
    void payoutAndCutBothRise() {
        for (int worth = VillagerFee.FLAT_UP_TO_EMERALDS; worth < DEAREST / EMERALD; worth++) {
            int counted = VillagerFee.countedUnits(worth * EMERALD);
            int next = VillagerFee.countedUnits((worth + 1) * EMERALD);
            assertTrue(next > counted, "payout at " + worth);
            assertTrue((double) next / (worth + 1) < (double) counted / worth, "cut at " + worth);
        }
    }

    /** What the player ends up with, in 256ths: whole emeralds up to a stack, whole emerald blocks past it. */
    private static long handedOver(int valueUnits) {
        double owed = VillagerFee.countedUnits(valueUnits) * TradeEverythingBridge.PAYOUT_MARGIN;
        if (owed <= 64 * EMERALD) return (long) Math.floor(owed / EMERALD) * EMERALD;
        int block = 9 * EMERALD;
        return Math.min(64, (long) Math.floor(owed / block)) * block;
    }

    @Test
    @DisplayName("a dearer item never sells for less than a cheaper one, rounding and emerald blocks included")
    void dearerNeverSellsForLess() {
        long before = 0;
        for (int units = 1; units <= DEAREST; units++) {
            long now = handedOver(units);
            if (now < before) fail("worth " + units + "/256 hands over " + now + ", less than " + before);
            before = now;
        }
    }

    @Test
    @DisplayName("no jump where the bigger cut begins")
    void smoothAtTheStart() {
        for (int units = FLAT - 512; units <= FLAT + 512; units++) {
            int step = VillagerFee.countedUnits(units + 1) - VillagerFee.countedUnits(units);
            assertTrue(step == 0 || step == 1, "step " + step + " at " + units);
        }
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

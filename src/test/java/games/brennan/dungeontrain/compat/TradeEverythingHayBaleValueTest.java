package games.brennan.dungeontrain.compat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** {@link TradeEverythingBridge#hayBaleValue(int)}: a hay bale is worth the nine wheat in it. */
final class TradeEverythingHayBaleValueTest {

    private static final int EMERALD_SIXTEENTHS = 16;
    /** TE's price for wheat: the flat common-item one. */
    private static final int WHEAT = 1;

    private static int payout(int count, int valueSixteenths) {
        return (int) Math.floor(count * valueSixteenths * TradeEverythingBridge.PAYOUT_MARGIN / EMERALD_SIXTEENTHS);
    }

    @Test
    @DisplayName("a bale is worth nine wheat, whatever wheat is worth")
    void nineWheat() {
        assertEquals(9, TradeEverythingBridge.hayBaleValue(WHEAT));
        assertEquals(36, TradeEverythingBridge.hayBaleValue(4));
    }

    @Test
    @DisplayName("bales pay exactly what the same wheat loose does")
    void paysTheSameAsLooseWheat() {
        int bale = TradeEverythingBridge.hayBaleValue(WHEAT);
        assertEquals(2, payout(5, bale), "five bales sell for two emeralds");
        for (int bales = 1; bales <= 64; bales++) {
            assertEquals(payout(bales * 9, WHEAT), payout(bales, bale), bales + " bales");
        }
    }
}

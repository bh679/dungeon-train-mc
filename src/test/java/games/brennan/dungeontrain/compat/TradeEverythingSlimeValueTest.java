package games.brennan.dungeontrain.compat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** {@link TradeEverythingBridge#SLIME_BALL_VALUE_256THS}: what slime sells for, by TE's batching rule. */
final class TradeEverythingSlimeValueTest {

    private static final int EMERALD = 256;
    private static final int BALLS_PER_BLOCK = 9;
    /** TE's {@code TradePricer.ACCEPTABLE_OVERPAY}: a batch losing more than this is skipped for a bigger one. */
    private static final double ACCEPTABLE_ROUNDING_LOSS = 0.10;

    /** The row TE quotes, as "items -> emeralds". */
    private static String row(int value256ths) {
        double perItem = value256ths * TradeEverythingBridge.PAYOUT_MARGIN;
        for (int items = 1; items <= 64; items++) {
            double paid = items * perItem;
            int emeralds = (int) Math.floor(paid / EMERALD);
            if (emeralds < 1) continue;
            if (items == 1 || (paid - emeralds * EMERALD) / paid <= ACCEPTABLE_ROUNDING_LOSS) {
                return items + " -> " + emeralds;
            }
        }
        throw new AssertionError("no batch within tolerance for value " + value256ths);
    }

    @Test
    @DisplayName("11 slime balls sell for 1 emerald")
    void balls() {
        assertEquals("11 -> 1", row(TradeEverythingBridge.SLIME_BALL_VALUE_256THS));
    }

    @Test
    @DisplayName("5 slime blocks sell for 4 emeralds, no longer 1 each")
    void blocks() {
        assertEquals("5 -> 4", row(BALLS_PER_BLOCK * TradeEverythingBridge.SLIME_BALL_VALUE_256THS));
    }
}

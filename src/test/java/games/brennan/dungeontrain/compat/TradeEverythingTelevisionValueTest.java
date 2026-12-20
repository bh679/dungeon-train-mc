package games.brennan.dungeontrain.compat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** {@link TradeEverythingBridge#TELEVISION_VALUE_256THS}: a TV is worth half an emerald after the margin. */
final class TradeEverythingTelevisionValueTest {

    private static final int EMERALD = 256;

    /** Whole emeralds {@code count} televisions pay out after the margin, floored as TE does. */
    private static int payout(int count, int value256ths) {
        return (int) Math.floor(count * value256ths * TradeEverythingBridge.PAYOUT_MARGIN / EMERALD);
    }

    @Test
    @DisplayName("two televisions sell for exactly one emerald, one alone for none")
    void twoForOneEmerald() {
        assertEquals(0, payout(1, TradeEverythingBridge.TELEVISION_VALUE_256THS));
        assertEquals(1, payout(2, TradeEverythingBridge.TELEVISION_VALUE_256THS));
        assertEquals(0, payout(2, TradeEverythingBridge.TELEVISION_VALUE_256THS - 1),
            "the smallest value that pays it");
    }
}

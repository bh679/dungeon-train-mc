package games.brennan.dungeontrain.market;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MarketFeeTest {

    private static final long HUNDRED_EMERALDS = 100L * 16;

    @Test
    void cutDoublesWithEachOpenListing() {
        int[] expected = {3, 6, 12, 24, 48, 96, 192, 384, 768, 1536};
        for (int open = 0; open < 10; open++) {
            assertEquals(expected[open], MarketFee.emeralds(HUNDRED_EMERALDS, open), "open=" + open);
            assertEquals(expected[open], MarketFee.percent(open));
        }
    }

    @Test
    void eleventhListingIsRefused() {
        assertEquals(-1, MarketFee.emeralds(HUNDRED_EMERALDS, 10));
        assertEquals(-1, MarketFee.percent(10));
        assertEquals(-1, MarketFee.emeralds(HUNDRED_EMERALDS, -1));
    }

    @Test
    void roundsUpAndNeverBelowOne() {
        assertEquals(1, MarketFee.emeralds(0, 0), "unvalued item still costs one");
        assertEquals(1, MarketFee.emeralds(16, 0), "one emerald item: 0.03 rounds up to 1");
        assertEquals(2, MarketFee.emeralds(34L * 16, 0), "34 emeralds: 1.02 rounds up to 2");
        assertEquals(3, MarketFee.emeralds(HUNDRED_EMERALDS, 0), "exactly 3, not 4");
        assertEquals(1, MarketFee.emeralds(-50, 0));
    }

    @Test
    void hugeValuesDoNotOverflow() {
        assertEquals(Integer.MAX_VALUE, MarketFee.emeralds(Long.MAX_VALUE / 4096, 9));
    }
}

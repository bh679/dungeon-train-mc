package games.brennan.dungeontrain.market;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MarketFeeTest {

    private static final long THOUSAND_EMERALDS = 1000L * 16;

    @Test
    void cutDoublesWithEachOpenListing() {
        int[] percent = {3, 6, 12, 24, 48, 96, 192, 384, 768, 1536};
        for (int open = 0; open < 10; open++) {
            assertEquals(percent[open] * 10, MarketFee.emeralds(THOUSAND_EMERALDS, open), "open=" + open);
            assertEquals(percent[open], MarketFee.percent(open));
        }
    }

    @Test
    void eleventhListingIsRefused() {
        assertEquals(-1, MarketFee.emeralds(THOUSAND_EMERALDS, 10));
        assertEquals(-1, MarketFee.percent(10));
        assertEquals(-1, MarketFee.emeralds(THOUSAND_EMERALDS, -1));
    }

    @Test
    void roundsUpAndNeverBelowMinimum() {
        assertEquals(10, MarketFee.MIN_EMERALDS);
        assertEquals(10, MarketFee.emeralds(0, 0), "unvalued item still costs the minimum");
        assertEquals(10, MarketFee.emeralds(16, 0), "one emerald item: 0.03 lifted to the minimum");
        assertEquals(10, MarketFee.emeralds(100L * 16, 0), "100 emeralds: 3 lifted to the minimum");
        assertEquals(11, MarketFee.emeralds(340L * 16, 0), "340 emeralds: 10.2 rounds up to 11");
        assertEquals(30, MarketFee.emeralds(THOUSAND_EMERALDS, 0), "exactly 30, not 31");
        assertEquals(10, MarketFee.emeralds(-50, 0));
    }

    @Test
    void hugeValuesDoNotOverflow() {
        assertEquals(Integer.MAX_VALUE, MarketFee.emeralds(Long.MAX_VALUE / 4096, 9));
    }
}

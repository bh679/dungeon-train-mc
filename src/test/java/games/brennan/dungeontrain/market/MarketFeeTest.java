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

    @Test
    void anElytraCostsItsFullWorthDoubledPerOpenListing() {
        long elytra = 40L * 16;
        assertEquals(40, MarketFee.emeralds(elytra, elytra, 0));
        assertEquals(80, MarketFee.emeralds(elytra, elytra, 1));
        assertEquals(160, MarketFee.emeralds(elytra, elytra, 2));
        assertEquals(502, MarketFee.emeralds(502L * 16, 502L * 16, 0), "Mending + Unbreaking III");
        assertEquals(10, MarketFee.emeralds(4L * 16, 4L * 16, 0), "a worn-out elytra still pays the minimum");
    }

    @Test
    void aBoxPaysFullWorthOnlyForTheElytrasInIt() {
        // 1000 emeralds of other things (30) plus a 40-emerald elytra (40).
        assertEquals(70, MarketFee.emeralds(THOUSAND_EMERALDS + 40L * 16, 40L * 16, 0));
        assertEquals(MarketFee.emeralds(THOUSAND_EMERALDS, 0), MarketFee.emeralds(THOUSAND_EMERALDS, 0, 0));
        assertEquals(Integer.MAX_VALUE, MarketFee.emeralds(Long.MAX_VALUE / 4096, Long.MAX_VALUE / 4096, 9));
    }
}

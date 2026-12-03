package games.brennan.dungeontrain.market;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The deal-closing advancements come with the collected lot's offer mark: {@link MarketAdvancements#forCollected}. */
class MarketAdvancementsTest {

    @Test
    void collectingWhatAnAcceptedOfferWonEarnsASuccessfulBusinessRelationship() {
        assertEquals(MarketAdvancements.OFFER_ACCEPTED, MarketAdvancements.forCollected("won"));
    }

    @Test
    void collectingThePaymentFromAnOfferYouAcceptedEarnsDoneDeal() {
        assertEquals(MarketAdvancements.ACCEPTED_OFFER, MarketAdvancements.forCollected("paid"));
    }

    @Test
    void anExactBuyOrAnOlderRelayEarnsNothing() {
        assertNull(MarketAdvancements.forCollected(null));
        assertNull(MarketAdvancements.forCollected(""));
        assertNull(MarketAdvancements.forCollected("bought"));
    }
}

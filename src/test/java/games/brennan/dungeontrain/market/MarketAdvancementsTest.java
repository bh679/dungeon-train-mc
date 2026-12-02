package games.brennan.dungeontrain.market;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** "Your offer was accepted" is read off the Collect box: {@link MarketAdvancements#hasAcceptedOffer}. */
class MarketAdvancementsTest {

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    @Test
    void aLotFromAnAcceptedOfferEarnsIt() {
        assertTrue(MarketAdvancements.hasAcceptedOffer(json(
            "{\"box\":[{\"id\":\"a\",\"reason\":\"bought\",\"viaOffer\":true,\"item\":{\"id\":\"minecraft:dirt\"}}]}")));
    }

    @Test
    void anExactBuyLeftInTheBoxDoesNot() {
        assertFalse(MarketAdvancements.hasAcceptedOffer(json(
            "{\"box\":[{\"id\":\"a\",\"reason\":\"bought\",\"item\":{\"id\":\"minecraft:dirt\"}}]}")));
    }

    @Test
    void aLotStillBeingCheckedStillCounts() {
        // The offer was accepted; only showing the item waits on screening.
        assertTrue(MarketAdvancements.hasAcceptedOffer(json(
            "{\"box\":[{\"id\":\"a\",\"reason\":\"bought\",\"viaOffer\":true,\"screen\":\"pending\"}]}")));
    }

    @Test
    void anOlderRelayOrAnOddAnswerGrantsNothing() {
        assertFalse(MarketAdvancements.hasAcceptedOffer(null));
        assertFalse(MarketAdvancements.hasAcceptedOffer(json("{}")));
        assertFalse(MarketAdvancements.hasAcceptedOffer(json("{\"box\":{}}")));
        assertFalse(MarketAdvancements.hasAcceptedOffer(json("{\"box\":[1,{\"viaOffer\":\"true\"},{\"viaOffer\":false}]}")));
    }
}

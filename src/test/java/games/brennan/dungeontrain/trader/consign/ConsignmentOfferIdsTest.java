package games.brennan.dungeontrain.trader.consign;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The offer ids a visit or box answer holds: a new one is what makes the window join it to the visit. */
class ConsignmentOfferIdsTest {

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    @Test
    void collectsOffersAcrossListings() {
        JsonObject box = json("{\"listings\":[{\"id\":\"l1\",\"offers\":[{\"id\":\"o1\"},{\"id\":\"o2\"}]},"
            + "{\"id\":\"l2\",\"offers\":[{\"id\":\"o3\"}]},{\"id\":\"l3\"}]}");
        assertEquals(Set.of("o1", "o2", "o3"), ConsignmentSession.offerIds(box));
    }

    @Test
    void noListingsMeansNoOffers() {
        assertTrue(ConsignmentSession.offerIds(json("{}")).isEmpty());
        assertTrue(ConsignmentSession.offerIds(json("{\"listings\":[1,null]}")).isEmpty());
    }
}

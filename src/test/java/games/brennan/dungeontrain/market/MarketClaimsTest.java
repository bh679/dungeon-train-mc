package games.brennan.dungeontrain.market;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarketClaimsTest {

    private static final String UUID = "bb".repeat(16);
    private static final String ACCOUNT = "proven:" + UUID;
    private static final String WORLD = "b1".repeat(16);

    private static String doc(String kind, String uuid, String account, String world, long exp) {
        JsonObject lot = new JsonObject();
        lot.addProperty("id", "0".repeat(24));
        lot.addProperty("token", "t".repeat(32));
        lot.addProperty("blob", "QUJD");
        JsonArray lots = new JsonArray();
        lots.add(lot);
        JsonObject d = new JsonObject();
        d.addProperty("account", account);
        d.addProperty("world", world);
        d.add("lots", lots);
        JsonObject o = new JsonObject();
        o.addProperty("v", 1);
        o.addProperty("kind", kind);
        o.addProperty("uuid", uuid);
        o.addProperty("exp", exp);
        o.add("doc", d);
        return o.toString();
    }

    @Test
    void readsLotsAddressedToThisAccountAndWorld() {
        Optional<List<MarketClaims.Lot>> lots = MarketClaims.parse(doc(MarketClaims.KIND, UUID, ACCOUNT, WORLD, 2000), UUID, ACCOUNT, WORLD, 1000);
        assertTrue(lots.isPresent());
        assertEquals("QUJD", lots.get().get(0).blob());
        assertEquals(null, lots.get().get(0).offer(), "an older relay's lot carries no offer mark");
    }

    @Test
    void readsTheOfferMarkOfALotThatChangedHandsThroughAnAcceptedOffer() {
        JsonObject o = com.google.gson.JsonParser.parseString(doc(MarketClaims.KIND, UUID, ACCOUNT, WORLD, 2000)).getAsJsonObject();
        o.getAsJsonObject("doc").getAsJsonArray("lots").get(0).getAsJsonObject().addProperty("offer", "won");
        Optional<List<MarketClaims.Lot>> lots = MarketClaims.parse(o.toString(), UUID, ACCOUNT, WORLD, 1000);
        assertTrue(lots.isPresent());
        assertEquals("won", lots.get().get(0).offer());
    }

    @Test
    void refusesAnythingNotForThisWorldPlayerOrAccount() {
        assertTrue(MarketClaims.parse(doc(MarketClaims.KIND, UUID, ACCOUNT, "c1".repeat(16), 2000), UUID, ACCOUNT, WORLD, 1000).isEmpty());
        assertTrue(MarketClaims.parse(doc(MarketClaims.KIND, "aa".repeat(16), ACCOUNT, WORLD, 2000), UUID, ACCOUNT, WORLD, 1000).isEmpty());
        assertTrue(MarketClaims.parse(doc(MarketClaims.KIND, UUID, "unproven:" + UUID, WORLD, 2000), UUID, ACCOUNT, WORLD, 1000).isEmpty());
        assertTrue(MarketClaims.parse(doc("restore", UUID, ACCOUNT, WORLD, 2000), UUID, ACCOUNT, WORLD, 1000).isEmpty());
        assertTrue(MarketClaims.parse(doc(MarketClaims.KIND, UUID, ACCOUNT, WORLD, 999), UUID, ACCOUNT, WORLD, 1000).isEmpty(), "expired");
        assertTrue(MarketClaims.parse("garbage", UUID, ACCOUNT, WORLD, 1000).isEmpty());
    }

    @Test
    void unsignedOrBadlySignedAnswersGiveNothing() {
        JsonObject reply = new JsonObject();
        reply.addProperty("signed", doc(MarketClaims.KIND, UUID, ACCOUNT, WORLD, Long.MAX_VALUE));
        reply.addProperty("sig", "AAAA");
        assertTrue(MarketClaims.read(reply, UUID, ACCOUNT, WORLD, 1000).isEmpty());
        assertTrue(MarketClaims.read(new JsonObject(), UUID, ACCOUNT, WORLD, 1000).isEmpty());
    }
}

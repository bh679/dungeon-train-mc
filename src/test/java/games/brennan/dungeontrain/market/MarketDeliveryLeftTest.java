package games.brennan.dungeontrain.market;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Which lots a Riding Trader collect leaves in the Collect box for lack of inventory + backpack room. */
class MarketDeliveryLeftTest {

    @Test
    void everythingFitsLeavesNothing() {
        assertEquals(0, MarketDelivery.leftForLackOfRoom(3, 36, 5));
        assertEquals(0, MarketDelivery.leftForLackOfRoom(3, 36, 3));
    }

    @Test
    void tooFewSlotsLeavesTheRest() {
        assertEquals(2, MarketDelivery.leftForLackOfRoom(3, 36, 1));
        assertEquals(3, MarketDelivery.leftForLackOfRoom(3, 36, 0));
    }

    @Test
    void anotherLimitTighterThanRoomIsNotLackOfRoom() {
        // Only 2 tokens can be remembered, but 10 slots are free: lots held back are not about room.
        assertEquals(0, MarketDelivery.leftForLackOfRoom(5, 2, 10));
    }

    @Test
    void resultReading() {
        assertEquals(4, MarketDelivery.leftForLackOfRoom(MarketResult.failure("inventory_full"), 4));
        assertEquals(0, MarketDelivery.leftForLackOfRoom(MarketResult.failure("pending"), 4));
        assertEquals(0, MarketDelivery.leftForLackOfRoom(MarketResult.success(null), 4));
        JsonObject d = new JsonObject();
        d.addProperty("given", 1);
        d.addProperty("left", 2);
        assertEquals(2, MarketDelivery.leftForLackOfRoom(MarketResult.success(d), 3));
        assertEquals(0, MarketDelivery.leftForLackOfRoom(null, 3));
    }
}

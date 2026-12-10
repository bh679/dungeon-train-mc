package games.brennan.dungeontrain.net;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class ConsignmentStatePacketMergeTest {

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    @Test
    void unchangedPartsAreKept() {
        JsonObject prev = json("{\"status\":\"ok\",\"sel\":{\"id\":\"L1\",\"blob\":\"big\"},\"book\":[\"minecraft:stick\"]}");
        JsonObject next = ConsignmentStatePacket.merge(prev, "{\"status\":\"ok\",\"selSame\":true,\"bookSame\":true}");
        assertEquals("big", next.getAsJsonObject("sel").get("blob").getAsString());
        assertEquals(1, next.getAsJsonArray("book").size());
        assertFalse(next.has("selSame"));
        assertFalse(next.has("bookSame"));
    }

    @Test
    void anAbsentSelectionWithoutTheFlagMeansNone() {
        JsonObject prev = json("{\"sel\":{\"id\":\"L1\"}}");
        JsonObject next = ConsignmentStatePacket.merge(prev, "{\"status\":\"ok\"}");
        assertFalse(next.has("sel"));
    }

    @Test
    void aNewSelectionReplacesTheOld() {
        JsonObject prev = json("{\"sel\":{\"id\":\"L1\"}}");
        JsonObject next = ConsignmentStatePacket.merge(prev, "{\"sel\":{\"id\":\"L2\"}}");
        assertEquals("L2", next.getAsJsonObject("sel").get("id").getAsString());
    }

    @Test
    void theFirstPushHasNothingToKeep() {
        JsonObject next = ConsignmentStatePacket.merge(null, "{\"selSame\":true}");
        assertFalse(next.has("sel"));
        assertNull(ConsignmentStatePacket.merge(null, "not json"));
    }

    @Test
    void anUnchangedOfferDetailIsKeptAndAClosedOneGoes() {
        JsonObject prev = json("{\"offerSel\":{\"id\":\"O1\",\"items\":[{\"blob\":\"big\"}]}}");
        JsonObject kept = ConsignmentStatePacket.merge(prev, "{\"status\":\"ok\",\"offerSelSame\":true}");
        assertEquals("O1", kept.getAsJsonObject("offerSel").get("id").getAsString());
        assertFalse(kept.has("offerSelSame"));
        assertFalse(ConsignmentStatePacket.merge(prev, "{\"status\":\"ok\"}").has("offerSel"));
    }
}

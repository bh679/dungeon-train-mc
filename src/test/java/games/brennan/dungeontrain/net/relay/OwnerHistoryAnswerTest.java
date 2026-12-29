package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class OwnerHistoryAnswerTest {

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    @Test
    void theIndexAskCarriesNoSeqAndTheFrameAskCarriesIts() {
        JsonObject index = SharedCarriageClient.ownerHistoryBody(7, "s3cret", 0);
        assertEquals(7, index.get("id").getAsInt());
        assertEquals("s3cret", index.get("secret").getAsString());
        assertFalse(index.has("seq"));
        assertEquals(4, SharedCarriageClient.ownerHistoryBody(7, "s3cret", 4).get("seq").getAsInt());
        assertEquals("", SharedCarriageClient.ownerHistoryBody(7, null, 0).get("secret").getAsString());
    }

    @Test
    void theOwnerIndexReadsLikeTheAdminOne() {
        assertEquals(List.of(1, 2, 5), SharedCarriageClient.parseHistoryIndex(json(
            "{\"ok\":true,\"id\":7,\"count\":3,\"history\":[{\"seq\":1,\"ts\":1,\"kind\":\"full\"},"
                + "{\"seq\":2,\"ts\":2,\"kind\":\"delta\"},{\"seq\":5,\"ts\":3,\"kind\":\"full\"}]}")));
        assertNull(SharedCarriageClient.parseHistoryIndex(null));
        assertNull(SharedCarriageClient.parseHistoryIndex(json("{\"error\":\"forbidden\"}")));
    }

    @Test
    void theOwnerFrameReadsLikeTheAdminOne() {
        SharedCarriageClient.HistoryFrame frame = SharedCarriageClient.parseHistoryFrame(json(
            "{\"ok\":true,\"id\":7,\"frame\":{\"seq\":3,\"baseSeq\":1,\"base\":\"B\",\"deltas\":[\"D1\",\"D2\"]}}"));
        assertEquals(3, frame.seq());
        assertEquals(1, frame.baseSeq());
        assertEquals("B", frame.base());
        assertEquals(List.of("D1", "D2"), frame.deltas());
        assertNull(SharedCarriageClient.parseHistoryFrame(json("{\"error\":\"unknown_carriage\"}")));
    }
}

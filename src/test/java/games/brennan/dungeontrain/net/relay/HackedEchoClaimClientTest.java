package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Fail-closed parsing of the relay's claim answer, and the body it sends. */
class HackedEchoClaimClientTest {

    @Test
    void onlyABooleanTrueIsAYes() {
        assertTrue(HackedEchoClaimClient.isFirst("{\"first\":true}"));
        assertFalse(HackedEchoClaimClient.isFirst("{\"first\":false,\"reason\":\"released\"}"));
        assertFalse(HackedEchoClaimClient.isFirst("{\"first\":\"true\"}"));
        assertFalse(HackedEchoClaimClient.isFirst("{\"first\":1}"));
        assertFalse(HackedEchoClaimClient.isFirst("{}"));
        assertFalse(HackedEchoClaimClient.isFirst("[true]"));
        assertFalse(HackedEchoClaimClient.isFirst(null));
    }

    @Test
    void retriesFitInsideTheThirtySecondDeadline() {
        long total = 0;
        for (long d : HackedEchoClaimClient.RETRY_DELAYS_SECONDS) total += d + 5; // + each try's timeout
        assertTrue(total + 5 <= 30, "all tries finish before HackedDropClaims destroys the item");
    }

    @Test
    void bodyCarriesClaimIdKeyBareUuidAndRecord() {
        UUID claim = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID by = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5");
        JsonObject b = HackedEchoClaimClient.body(claim, "0123abcd0123abcd", by, 42);
        assertEquals(claim.toString(), b.get("claimId").getAsString());
        assertEquals("0123abcd0123abcd", b.get("key").getAsString());
        assertEquals("069a79f444e94726a5befca90e38aaf5", b.get("byUuid").getAsString());
        assertEquals(42, b.get("recordId").getAsInt());
    }
}

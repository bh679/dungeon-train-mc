package games.brennan.dungeontrain.market;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A sign-in proof the relay no longer accepts: recognised, and the call sent once more with a fresh one. */
class MarketReproveTest {

    private static MarketClient.Reply reply(int status, String error) {
        JsonObject o = new JsonObject();
        if (error != null) o.addProperty("error", error);
        return new MarketClient.Reply(status, o);
    }

    private static JsonObject body(String serverId) {
        JsonObject b = new JsonObject();
        b.addProperty("uuid", "0123456789abcdef0123456789abcdef");
        b.addProperty("name", "Ash");
        if (serverId != null) b.addProperty("serverId", serverId);
        b.addProperty("idem", "k1");
        return b;
    }

    @Test
    void onlyA403NotProvenIsARefusedProof() {
        assertTrue(reply(403, "not_proven").notProven());
        assertFalse(reply(401, "not_proven").notProven());
        assertFalse(reply(403, "secret_required").notProven());
        assertFalse(reply(200, null).notProven());
        assertFalse(new MarketClient.Reply(0, null).notProven());
        assertTrue(reply(403, "not_proven").retryable(), "escrows still keep their items and try again");
    }

    @Test
    void theRetryCarriesTheFreshProofAndTheSameKey() {
        JsonObject refused = body("00000000aa");
        JsonObject retry = MarketService.retryBody(refused, "00000000bb");
        assertEquals("00000000bb", retry.get("serverId").getAsString());
        assertEquals("k1", retry.get("idem").getAsString());
        assertEquals("00000000aa", refused.get("serverId").getAsString(), "the refused body is left as it was");
    }

    @Test
    void noFreshProofMeansNoRetry() {
        assertNull(MarketService.retryBody(body("00000000aa"), null), "none could be had");
        assertNull(MarketService.retryBody(body("00000000aa"), "00000000aa"), "the same proof would be refused again");
        assertNull(MarketService.retryBody(body(null), "00000000bb"), "an unproven call has no proof to renew");
    }

    @Test
    void bodyUuidsReadBack() {
        UUID u = UUID.randomUUID();
        assertEquals(u, MarketClient.uuidOf(u.toString().replace("-", "")));
        assertNull(MarketClient.uuidOf("not-a-uuid"));
        assertNull(MarketClient.uuidOf(null));
    }
}

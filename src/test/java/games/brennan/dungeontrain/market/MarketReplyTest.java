package games.brennan.dungeontrain.market;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which relay answers leave a request to be tried again, and which settle it. */
class MarketReplyTest {

    private static MarketClient.Reply reply(int status, String error) {
        JsonObject o = new JsonObject();
        if (error != null) o.addProperty("error", error);
        return new MarketClient.Reply(status, o);
    }

    @Test
    void otherAnswersAreTriedAgain() {
        assertTrue(new MarketClient.Reply(0, null).retryable(), "never reached the relay");
        assertTrue(reply(429, "rate_limited").retryable());
        assertTrue(reply(500, "server_error").retryable());
        assertTrue(reply(503, null).retryable());
        assertTrue(reply(401, "not_proven").retryable());
        assertTrue(reply(403, "not_proven").retryable());
        assertTrue(reply(403, "secret_required").retryable());
        assertTrue(reply(404, "market_closed").retryable());
        assertTrue(reply(302, null).retryable());
    }

    @Test
    void anAnswerOrARefusalSettlesIt() {
        assertFalse(reply(400, "bad_item").retryable());
        assertFalse(reply(413, "request_too_large").retryable());
        assertFalse(reply(409, "listing_closed").retryable());
        assertFalse(reply(200, null).retryable());
        assertTrue(reply(200, null).ok());
        assertFalse(reply(200, "world_closed").ok());
        assertFalse(reply(403, "secret_required").ok());
        assertEquals("secret_required", reply(403, "secret_required").error());
    }

    @Test
    void aRefusedProofShowsAsUnconfirmedNotUnreachable() {
        assertEquals("not_proven", MarketService.failureCode(reply(403, "not_proven")));
        assertEquals("unreachable", MarketService.failureCode(new MarketClient.Reply(0, null)));
        assertEquals("unreachable", MarketService.failureCode(reply(503, null)));
        assertEquals("unreachable", MarketService.failureCode(reply(403, "secret_required")));
        assertEquals("listing_closed", MarketService.failureCode(reply(409, "listing_closed")));
    }
}

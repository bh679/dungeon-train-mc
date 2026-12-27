package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** The claim and chat-line bodies: optional fields appear only when they matter. */
final class LiveFeedClientBodiesTest {

    private static final UUID ME = UUID.fromString("11111111-2222-3333-4444-555555555555");

    @Test
    void claimSendsNoProtectedTimeExtras() {
        JsonObject plain = LiveFeedClient.claimBody(ME, "Alice", null, null, null, false, null, null, false);
        assertFalse(plain.has("takeoverExtraMs"));
        assertFalse(plain.has("holderVoteExtraMs"));
        assertEquals("Alice", plain.get("name").getAsString());
    }

    @Test
    void claimNamesThePlatformsTheStreamMustNotGoTo() {
        JsonObject claim = LiveFeedClient.claimBody(ME, "Alice", null, null, null, false, null, null, false);
        assertEquals("[\"twitch\",\"kick\"]", LiveFeedClient.withStreamOff(claim, List.of("twitch", "kick")).get("streamOff").toString());
        assertEquals("[]", LiveFeedClient.withStreamOff(claim, List.of()).get("streamOff").toString());
    }

    @Test
    void chatLineCarriesWeightOnlyAboveOne() {
        JsonObject one = LiveFeedClient.chatSendBody(ME, "Alice", "yes", 1);
        assertFalse(one.has("weight"));
        assertEquals("yes", one.get("content").getAsString());
        JsonObject three = LiveFeedClient.chatSendBody(ME, "Alice", "yes", 3);
        assertEquals(3, three.get("weight").getAsInt());
    }

    @Test
    void streamerDeleteCarriesTokenLineAndOnlyANamedRoom() {
        JsonObject one = LiveFeedClient.chatStreamerDeleteBody("tok", null, 9);
        assertEquals("{\"token\":\"tok\",\"line\":9}", one.toString());
        JsonObject second = LiveFeedClient.chatStreamerDeleteBody("tok", LiveFeedClient.CHANNEL_SECOND, 9);
        assertEquals("second", second.get("room").getAsString());
    }
}

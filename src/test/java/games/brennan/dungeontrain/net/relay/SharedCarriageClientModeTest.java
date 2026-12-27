package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Held-build uploads say which pool their world is in, so the relay can move a live carriage a Free Play
 * world touched into the Free Play pool. Train Builder saves pass no mode and must send none.
 */
class SharedCarriageClientModeTest {

    @Test
    void aModeIsSentAsGiven() {
        JsonObject body = new JsonObject();
        SharedCarriageClient.addMode(body, "freeplay");
        assertEquals("freeplay", body.get("mode").getAsString());
    }

    @Test
    void noModeMeansNoField() {
        JsonObject a = new JsonObject();
        SharedCarriageClient.addMode(a, null);
        assertFalse(a.has("mode"), "builder saves pass null and must never move a build");
        JsonObject b = new JsonObject();
        SharedCarriageClient.addMode(b, "");
        assertFalse(b.has("mode"));
    }
}

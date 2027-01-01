package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The call that tells the relay a session started on this computer, and what is logged of its answer. */
class VaultOpenClientTest {

    private static final UUID PLAYER = UUID.fromString("7b7774bd-61fc-44b5-9b8b-3f38ce70a443");
    private static final String TAG = "0123456789abcdef0123456789abcdef";

    @Test
    @DisplayName("the request names the player without dashes, the computer and the vault")
    void bodyNamesPlayerAndComputer() {
        JsonObject body = VaultOpenClient.body(PLAYER, TAG, "hard", 4L);
        assertEquals("7b7774bd61fc44b59b8b3f38ce70a443", body.get("uuid").getAsString());
        assertEquals(TAG, body.get("tag").getAsString());
        assertEquals("hard", body.get("difficulty").getAsString());
        assertEquals(4, body.get("base").getAsLong());
        assertEquals(1, body.get("v").getAsInt());
        assertFalse(VaultOpenClient.body(PLAYER, TAG, "hard", null).has("base"));
    }

    @Test
    @DisplayName("nothing is sent without the player's own proof")
    void proofIsRequired() {
        JsonObject body = VaultOpenClient.body(PLAYER, TAG, "hard", null);
        assertFalse(VaultOpenClient.hasProof(body.toString()));
        body.add("proof", new JsonObject());
        assertTrue(VaultOpenClient.hasProof(body.toString()));
    }

    @Test
    @DisplayName("the answer is one log line; a switched-off relay says nothing")
    void answerIsSummarised() {
        assertEquals("number 3, held by other, this computer is behind, 2 computer(s)",
            VaultOpenClient.summary("{\"ok\":true,\"seq\":3,\"held\":\"other\",\"behind\":true,\"computers\":2}"));
        assertEquals("number 0, held by none, 1 computer(s)",
            VaultOpenClient.summary("{\"ok\":true,\"seq\":0,\"held\":\"none\",\"behind\":false,\"computers\":1}"));
        assertNull(VaultOpenClient.summary("{\"ok\":true,\"off\":true}"));
    }
}

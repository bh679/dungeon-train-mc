package games.brennan.dungeontrain.client.bugresponse;

import games.brennan.dungeontrain.client.bugresponse.BugFixNotesClient.Prefs;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

final class BugFixNotesClientTest {

    private static final String UUID = "0f0e0d0c0b0a09080706050403020100";

    @Test
    @DisplayName("the payload carries the player and the choice")
    void payload() {
        assertEquals("{\"uuid\":\"" + UUID + "\",\"notes\":false}", BugFixNotesClient.buildPayload(UUID, false).toString());
        assertEquals("{\"uuid\":\"" + UUID + "\",\"notes\":true}", BugFixNotesClient.buildPayload(UUID, true).toString());
    }

    @Test
    @DisplayName("no uuid (no consent, developer chat off) means no request at all")
    void noUuidNoPayload() {
        assertNull(BugFixNotesClient.buildPayload(null, true));
        assertNull(BugFixNotesClient.buildPayload("", true));
    }

    @Test
    @DisplayName("a 200 parses both ways")
    void parses() {
        assertEquals(new Prefs(true, true), BugFixNotesClient.parse(200, "{\"ok\":true,\"notes\":true}"));
        assertEquals(new Prefs(true, false), BugFixNotesClient.parse(200, "{\"ok\":true,\"notes\":false}"));
    }

    @Test
    @DisplayName("an older relay, an error or an unreadable body fails rather than guessing")
    void failuresNeverGuess() {
        assertFalse(BugFixNotesClient.parse(404, "{\"error\":\"not_found\"}").ok());
        assertFalse(BugFixNotesClient.parse(400, "{\"error\":\"bad_uuid\"}").ok());
        assertFalse(BugFixNotesClient.parse(200, "{\"notes\":\"yes\"}").ok());
        assertFalse(BugFixNotesClient.parse(200, "{\"ok\":true}").ok());
        assertFalse(BugFixNotesClient.parse(200, "[]").ok());
        assertFalse(BugFixNotesClient.parse(200, "not json").ok());
        assertFalse(BugFixNotesClient.parse(200, null).ok());
    }
}

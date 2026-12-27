package games.brennan.dungeontrain.client.loadingnews;

import games.brennan.dungeontrain.client.CachedRelayAnswer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RegularPlayerTest {

    @Test
    @DisplayName("Reads the relay's yes and no")
    void parse_answers() {
        assertEquals(true, RegularPlayer.parse("{\"ok\":true,\"regular\":true}"));
        assertEquals(false, RegularPlayer.parse("{\"ok\":true,\"regular\":false}"));
    }

    @Test
    @DisplayName("Anything else is no answer")
    void parse_notAnAnswer() {
        for (String body : new String[] {null, "", "[]", "{}", "{\"regular\":[]}"}) {
            assertNull(RegularPlayer.parse(body), body);
        }
    }

    @Test
    @DisplayName("Asks once every ten minutes")
    void due_everyTenMinutes() {
        assertTrue(RegularPlayer.due(5L, 0L));
        assertFalse(RegularPlayer.due(1_000L + RegularPlayer.TTL_MS - 1, 1_000L));
        assertTrue(RegularPlayer.due(1_000L + RegularPlayer.TTL_MS, 1_000L));
    }

    @Test
    @DisplayName("Without internet consent nobody is a regular and the relay is never asked")
    void noConsent_asksNothing() {
        assertFalse(CachedRelayAnswer.consented());
        // Asking needs the running game's player, which a unit test hasn't got, so asking here would throw.
        assertDoesNotThrow(RegularPlayer::refresh);
        assertFalse(RegularPlayer.isRegular());
    }
}

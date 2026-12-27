package games.brennan.dungeontrain.client;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** When {@link PlayerPermissions} asks the relay again, and how it reads the answer. */
final class PlayerPermissionsTest {

    private static final long NOW = 100_000_000L;

    @Test
    @DisplayName("asks at once, then every ten minutes")
    void due() {
        assertTrue(PlayerPermissions.due(NOW, 0L));
        assertFalse(PlayerPermissions.due(NOW, NOW - PlayerPermissions.TTL_MS + 1));
        assertTrue(PlayerPermissions.due(NOW, NOW - PlayerPermissions.TTL_MS));
    }

    @Test
    @DisplayName("reads the relay's list, and nothing else")
    void parse() {
        assertEquals(Set.of(PlayerPermissions.SAVE_LIST),
                PlayerPermissions.parse("{\"ok\":true,\"permissions\":[\"save_list\"]}"));
        assertEquals(Set.of(), PlayerPermissions.parse("{\"ok\":true,\"permissions\":[]}"));
        assertNull(PlayerPermissions.parse("{\"error\":\"not_found\"}"));
        assertNull(PlayerPermissions.parse("{\"permissions\":\"save_list\"}"));
        assertNull(PlayerPermissions.parse(""));
    }
}

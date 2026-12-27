package games.brennan.dungeontrain.client;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldPauseClientTest {

    @Test
    @DisplayName("the pause screen comes back when closed, never over another screen or for the dead")
    void whenToShow() {
        assertTrue(WorldPauseClient.shouldShow(true, true, true, false));
        assertFalse(WorldPauseClient.shouldShow(false, true, true, false), "not paused");
        assertFalse(WorldPauseClient.shouldShow(true, false, true, false), "not in a world");
        assertFalse(WorldPauseClient.shouldShow(true, true, false, false), "dead: the death screen stays");
        assertFalse(WorldPauseClient.shouldShow(true, true, true, true), "a screen is already up");
    }
}

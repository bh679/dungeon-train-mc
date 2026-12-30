package games.brennan.dungeontrain.client.live.cinematic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CombatWatchTest {

    @Test
    @DisplayName("Quiet only five seconds after the last blow, with no hostile mob near")
    void quiet() {
        assertFalse(CombatWatch.quiet(1000, 1000, false));
        assertFalse(CombatWatch.quiet(1099, 1000, false));
        assertTrue(CombatWatch.quiet(1100, 1000, false));
    }

    @Test
    @DisplayName("A hostile mob close by is never quiet, however long since the last blow")
    void hostileNear() {
        assertFalse(CombatWatch.quiet(100_000, 0, true));
    }
}

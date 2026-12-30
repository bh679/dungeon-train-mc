package games.brennan.dungeontrain.combat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tests for {@link WebBreaking}: from which level a cobweb is broken, and how long it takes. */
final class WebBreakingTest {

    @Test
    @DisplayName("nothing up to level 20, friends' webs from 21, their own from 81")
    void levels() {
        assertFalse(WebBreaking.freesAllies(20));
        assertTrue(WebBreaking.freesAllies(21));
        assertTrue(WebBreaking.freesAllies(81));
        assertFalse(WebBreaking.freesItself(21));
        assertFalse(WebBreaking.freesItself(80));
        assertTrue(WebBreaking.freesItself(81));
    }

    @Test
    @DisplayName("webs start after boats are done")
    void laterThanBoats() {
        assertTrue(WebBreaking.ALLY_LEVEL > BoatBreaking.OWN_LEVEL);
    }

    @Test
    @DisplayName("a player's time, but never over five seconds")
    void breakTime() {
        assertEquals(8, WebBreaking.breakTicks(8), "sword");
        assertEquals(100, WebBreaking.breakTicks(400), "bare hands");
        assertEquals(100, WebBreaking.breakTicks(Integer.MAX_VALUE), "mining fatigue");
    }
}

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
    @DisplayName("as long as a player: 8 ticks with a sword, 400 bare-handed")
    void breakTime() {
        assertEquals(8, ticksToBreak(8, 8, 0));
        assertEquals(400, ticksToBreak(400, 400, 0));
    }

    @Test
    @DisplayName("a speed gained halfway counts from then on")
    void hasteHalfway() {
        assertEquals(300, ticksToBreak(400, 200, 200));
    }

    /** At {@code first} ticks for the whole web, then at {@code then} from tick {@code changeAt} on. */
    private static int ticksToBreak(int first, int then, int changeAt) {
        double progress = 0;
        int tick = 0;
        while (!WebBreaking.isBroken(progress)) {
            progress = WebBreaking.advance(progress, tick < changeAt ? first : then);
            tick++;
        }
        return tick;
    }
}

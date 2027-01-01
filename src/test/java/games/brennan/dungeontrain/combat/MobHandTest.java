package games.brennan.dungeontrain.combat;

import games.brennan.dungeontrain.combat.MobHand.Held;
import games.brennan.dungeontrain.combat.MobHand.Use;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MobHandTest {

    private static Held held(Use use, int since, int renewed) {
        return new Held(use, null, since, renewed, since);
    }

    @Test
    void oneUseAtATime() {
        Held block = held(Use.BUILD, 100, 120);
        assertTrue(MobHand.free(null, Use.PEARL, 120, false));
        assertTrue(MobHand.free(block, Use.BUILD, 121, false));
        assertFalse(MobHand.free(block, Use.PEARL, 121, false));
    }

    @Test
    void gettingBackOnTheTrainTakesOver() {
        assertTrue(MobHand.free(held(Use.BUILD, 100, 120), Use.PEARL, 121, true));
    }

    @Test
    void aForgottenItemDoesNotBlockTheHandForGood() {
        Held block = held(Use.BLOCK_EXIT, 100, 120);
        assertFalse(MobHand.free(block, Use.PEARL, 120 + MobHand.STALE_TICKS, false));
        assertTrue(MobHand.free(block, Use.PEARL, 121 + MobHand.STALE_TICKS, false));
    }

    @Test
    void outForHalfASecondBeforeItIsUsed() {
        Held pearl = held(Use.PEARL, 100, 105);
        assertFalse(MobHand.ready(pearl, Use.PEARL, 99 + MobHand.READY_TICKS));
        assertTrue(MobHand.ready(pearl, Use.PEARL, 100 + MobHand.READY_TICKS));
        assertFalse(MobHand.ready(pearl, Use.BUILD, 200));
        assertFalse(MobHand.ready(null, Use.PEARL, 200));
    }
}

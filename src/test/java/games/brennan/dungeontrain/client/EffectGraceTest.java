package games.brennan.dungeontrain.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EffectGraceTest {

    private static int idle(int left, int ticks) {
        for (int i = 0; i < ticks; i++) left = EffectGrace.next(left, false);
        return left;
    }

    @Test
    void showsAtOnce() {
        assertTrue(EffectGrace.next(0, true) > 0);
    }

    /** A jump or a lull shorter than the grace keeps the icon, and the cause coming back refills it. */
    @Test
    void survivesAShortGap() {
        int left = idle(EffectGrace.next(0, true), EffectGrace.GRACE_TICKS - 1);
        assertTrue(left > 0);
        assertEquals(EffectGrace.GRACE_TICKS, EffectGrace.next(left, true));
    }

    @Test
    void clearsAfterTheGraceAndStaysClear() {
        int left = idle(EffectGrace.next(0, true), EffectGrace.GRACE_TICKS);
        assertEquals(0, left);
        assertEquals(0, idle(left, 5));
    }
}

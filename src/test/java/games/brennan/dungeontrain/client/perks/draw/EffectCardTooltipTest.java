package games.brennan.dungeontrain.client.perks.draw;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Which effect card the mouse is over, against vanilla's own card layout. */
class EffectCardTooltipTest {

    private static final int W = EffectCardTooltip.WIDE_WIDTH;

    private static int row(int shown, int active, int y) {
        return EffectCardTooltip.rowAt(shown, EffectCardTooltip.step(active), W, 10, y);
    }

    @Test
    void spacingSqueezesPastFiveEffects() {
        assertEquals(33, EffectCardTooltip.step(1));
        assertEquals(33, EffectCardTooltip.step(5));
        assertEquals(26, EffectCardTooltip.step(6));
        assertEquals(12, EffectCardTooltip.step(12));
    }

    @Test
    void findsCardsAndGapsWhenUnsqueezed() {
        assertEquals(0, row(5, 5, 0));
        assertEquals(0, row(5, 5, 31));
        assertEquals(-1, row(5, 5, 32));
        assertEquals(1, row(5, 5, 33));
        assertEquals(4, row(5, 5, 163));
        assertEquals(-1, row(5, 5, 164));
    }

    @Test
    void overlapGoesToTheCardOnTop() {
        assertEquals(0, row(6, 6, 25));
        assertEquals(1, row(6, 6, 26));
        assertEquals(5, row(6, 6, 161));
        assertEquals(-1, row(6, 6, 162));
    }

    @Test
    void hiddenEffectsStillSqueezeTheList() {
        // two cards shown of 12 active: the second sits at 12, not 33
        assertEquals(0, row(2, 12, 11));
        assertEquals(1, row(2, 12, 12));
        assertEquals(-1, row(2, 12, 44));
    }

    @Test
    void nothingOutsideTheList() {
        assertEquals(-1, row(0, 0, 0));
        assertEquals(-1, row(1, 1, -1));
        assertEquals(-1, EffectCardTooltip.rowAt(1, 33, W, -1, 5));
        assertEquals(0, EffectCardTooltip.rowAt(1, 33, W, W - 1, 5));
        assertEquals(-1, EffectCardTooltip.rowAt(1, 33, W, W, 5));
    }
}

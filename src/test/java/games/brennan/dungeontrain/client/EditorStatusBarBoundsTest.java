package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.client.live.LivePillSlot;
import games.brennan.dungeontrain.client.live.LivePillSlot.Bounds;
import org.junit.jupiter.api.Test;

import static games.brennan.dungeontrain.client.EditorStatusHudOverlay.NO_WEIGHT_LINE;
import static games.brennan.dungeontrain.client.EditorStatusHudOverlay.barBounds;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The editor status bar owns the top-middle: a box over it (Jade's) moves down below it. */
class EditorStatusBarBoundsTest {

    private static final int SCREEN = 400;
    private static final int LINE = 9;

    @Test
    void theBarAloneCoversItsBackdrop() {
        Bounds b = barBounds(SCREEN, 100, NO_WEIGHT_LINE, LINE);
        assertEquals(146, b.left(), "text starts at 150, backdrop pads 4");
        assertEquals(254, b.right());
        assertEquals(8 + LINE + 4, b.bottom(), "top offset + line + pad");
    }

    @Test
    void theWeightLineLowersTheBottom() {
        Bounds alone = barBounds(SCREEN, 100, NO_WEIGHT_LINE, LINE);
        Bounds withWeight = barBounds(SCREEN, 100, 40, LINE);
        assertEquals(EditorStatusHudOverlay.weightY(LINE) + LINE + 4, withWeight.bottom());
        assertTrue(withWeight.bottom() > alone.bottom());
        assertEquals(alone.left(), withWeight.left(), "a narrower weight line does not widen it");
    }

    @Test
    void aWeightLineWiderThanTheBarWidensIt() {
        Bounds b = barBounds(SCREEN, 20, 60, LINE);
        assertEquals(EditorStatusHudOverlay.centredX(SCREEN, 60) - 4, b.left());
        assertEquals(EditorStatusHudOverlay.centredX(SCREEN, 60) + 60 + 4, b.right());
    }

    @Test
    void aBoxAtTheTopMiddleMovesBelowTheBar() {
        Bounds bar = barBounds(SCREEN, 100, 40, LINE);
        int top = 1;
        int moved = top + LivePillSlot.shift(160, 240, top, bar);
        assertTrue(moved > bar.bottom());
    }

    @Test
    void aBoxInACornerStaysPut() {
        assertEquals(0, LivePillSlot.shift(0, 80, 1, barBounds(SCREEN, 100, 40, LINE)));
    }

    @Test
    void theLivePillAndTheBarStack() {
        Bounds pill = new Bounds(150, 250, 18);
        Bounds bar = barBounds(SCREEN, 100, 40, LINE);
        int top = 1;
        int afterPill = top + LivePillSlot.shift(160, 240, top, pill);
        int afterBar = afterPill + LivePillSlot.shift(160, 240, afterPill, bar);
        assertTrue(afterBar > pill.bottom() && afterBar > bar.bottom(), "clear of both");
        assertEquals(0, LivePillSlot.shift(160, 240, afterBar, bar), "and never moves twice");
    }
}

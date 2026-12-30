package games.brennan.dungeontrain.compat.vista;

import net.minecraft.world.InteractionHand;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which hand a left-click toggles, and when a shift-click stops at the head. */
final class TvItemsTest {

    @Test
    @DisplayName("a TV in the main hand toggles whatever the offhand holds")
    void mainHandWins() {
        assertEquals(InteractionHand.MAIN_HAND, TvItems.toggleHand(true, false, false));
        assertEquals(InteractionHand.MAIN_HAND, TvItems.toggleHand(true, false, true));
    }

    @Test
    @DisplayName("an offhand TV toggles only with an empty main hand; a sword in the main hand keeps the click")
    void offhandNeedsEmptyMain() {
        assertEquals(InteractionHand.OFF_HAND, TvItems.toggleHand(false, true, true));
        assertNull(TvItems.toggleHand(false, false, true));
        assertNull(TvItems.toggleHand(false, true, false));
        assertNull(TvItems.toggleHand(false, false, false));
    }

    @Test
    @DisplayName("a shift-click stops once a TV has gone onto a bare head")
    void stopsOnceWorn() {
        assertTrue(TvItems.stopsAfterWearing(true, true, true));
    }

    @Test
    @DisplayName("a covered head, a TV that stayed off, and other hats keep the ordinary shift-click")
    void ordinaryShiftClicks() {
        assertFalse(TvItems.stopsAfterWearing(true, false, true));
        assertFalse(TvItems.stopsAfterWearing(true, true, false));
        assertFalse(TvItems.stopsAfterWearing(false, true, true));
    }
}

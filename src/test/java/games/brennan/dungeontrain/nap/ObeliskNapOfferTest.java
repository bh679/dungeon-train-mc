package games.brennan.dungeontrain.nap;

import net.minecraft.world.InteractionHand;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link NapBedEvents#offersNap}: one right-click on a full Respawn Obelisk offers the nap once, though
 * the client sends both hands' uses for it. A second offer replaced the first prompt, whose close
 * answered "no" and cancelled the offer, so Main Menu then saved nothing.
 */
final class ObeliskNapOfferTest {

    @Test
    @DisplayName("a full obelisk offers on the main hand's click only")
    void fullObeliskOffersOnceForBothHands() {
        assertTrue(NapBedEvents.offersNap(InteractionHand.MAIN_HAND, false));
        assertFalse(NapBedEvents.offersNap(InteractionHand.OFF_HAND, false));
    }

    @Test
    @DisplayName("the click whose gems fill the obelisk offers, whichever hand held them")
    void fillingClickOffers() {
        assertTrue(NapBedEvents.offersNap(InteractionHand.MAIN_HAND, true));
        assertTrue(NapBedEvents.offersNap(InteractionHand.OFF_HAND, true));
    }
}

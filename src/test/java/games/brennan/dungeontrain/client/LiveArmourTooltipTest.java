package games.brennan.dungeontrain.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** When the worn Live Eye or TV shows the armour Live Armour gives. */
class LiveArmourTooltipTest {

    @Test
    void wornWithThePerkShows() {
        assertTrue(LiveArmourTooltip.shows(true, true, 15.0));
    }

    @Test
    void oneNotWornStaysPlain() {
        assertFalse(LiveArmourTooltip.shows(false, true, 15.0));
    }

    @Test
    void otherHeadwearStaysPlain() {
        assertFalse(LiveArmourTooltip.shows(true, false, 15.0));
    }

    @Test
    void noPerkArmourStaysPlain() {
        assertFalse(LiveArmourTooltip.shows(true, true, 0.0));
    }
}

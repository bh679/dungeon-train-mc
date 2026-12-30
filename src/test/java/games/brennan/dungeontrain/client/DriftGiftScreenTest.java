package games.brennan.dungeontrain.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The gift slot goes above the chest whenever its panel fits there. */
class DriftGiftScreenTest {

    private static final int SMALLEST_SCREEN = 240;

    @Test
    void aSingleChestHasRoomAboveEvenOnTheSmallestScreen() {
        assertTrue(DriftGiftScreen.fitsAbove(windowTop(SMALLEST_SCREEN, 3)));
    }

    @Test
    void aDoubleChestOnTheSmallestScreenDoesNot() {
        assertFalse(DriftGiftScreen.fitsAbove(windowTop(SMALLEST_SCREEN, 6)));
        assertTrue(DriftGiftScreen.fitsAbove(windowTop(320, 6)));
    }

    @Test
    void thePanelMayTouchTheTopButNotPassIt() {
        assertTrue(DriftGiftScreen.fitsAbove(32));
        assertFalse(DriftGiftScreen.fitsAbove(31));
    }

    private static int windowTop(int screenHeight, int rows) {
        return (screenHeight - (114 + rows * 18)) / 2;
    }
}

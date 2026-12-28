package games.brennan.dungeontrain.client.engine;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where the engine's window goes with the Logbook open: {@link LogbookPanel#windowLeft}. */
class LogbookPanelTest {

    private static final int WINDOW = 176;

    @Test
    void closed_windowStaysInTheMiddle() {
        assertEquals((427 - WINDOW) / 2, LogbookPanel.windowLeft(false, WINDOW, 427));
    }

    @Test
    void wideScreen_windowStaysInTheMiddle() {
        assertEquals((640 - WINDOW) / 2, LogbookPanel.windowLeft(true, WINDOW, 640));
    }

    @Test
    void ordinaryScreen_windowMovesLeftSoBothFit() {
        for (int screen = 360; screen < 540; screen++) {
            int left = LogbookPanel.windowLeft(true, WINDOW, screen);
            assertTrue(left >= 2 && left + WINDOW + 2 + 176 <= screen, "screen " + screen + " left " + left);
        }
    }

    /** 320 is the narrowest the game scales its interface to. */
    @Test
    void narrowestScreen_leavesTheLogbookMostOfItsWidth() {
        int left = LogbookPanel.windowLeft(true, WINDOW, 320);
        assertEquals(2, left);
        assertTrue(320 - left - WINDOW >= 130);
    }
}

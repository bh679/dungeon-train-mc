package games.brennan.dungeontrain.portal.tribute;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The main menu's answer reaches one world only. */
class PendingMenuVisitTest {

    @Test
    @DisplayName("taken once, then gone")
    void takenOnce() {
        PendingMenuVisit.set(true);
        assertTrue(PendingMenuVisit.take());
        assertFalse(PendingMenuVisit.take());
    }

    @Test
    @DisplayName("an ordinary New World clears an answer left standing")
    void cleared() {
        PendingMenuVisit.set(true);
        PendingMenuVisit.set(false);
        assertFalse(PendingMenuVisit.take());
    }
}

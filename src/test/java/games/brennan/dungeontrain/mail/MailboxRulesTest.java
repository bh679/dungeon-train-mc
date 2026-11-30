package games.brennan.dungeontrain.mail;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MailboxRulesTest {

    @Test
    void threePressesInsideTheWindowAreATriple() {
        assertTrue(MailboxRules.isTriplePress(100, 105, 110));
        assertTrue(MailboxRules.isTriplePress(100, 110, 100 + MailboxRules.TRIPLE_WINDOW_TICKS));
    }

    @Test
    void slowOrMissingPressesAreNot() {
        assertFalse(MailboxRules.isTriplePress(100, 110, 100 + MailboxRules.TRIPLE_WINDOW_TICKS + 1));
        assertFalse(MailboxRules.isTriplePress(Long.MIN_VALUE, 105, 110), "only two presses so far");
        assertFalse(MailboxRules.isTriplePress(Long.MIN_VALUE, Long.MIN_VALUE, 110), "first press");
    }

    @Test
    void standingRightInFrontOfTheFaceCounts() {
        // face points south (+z): the cell in front is z + 1, feet at its centre
        assertTrue(MailboxRules.inFront(0.0, 0.0, 1.0, 0, 1));
        assertTrue(MailboxRules.inFront(0.6, 0.0, 2.0, 0, 1), "a little to one side, two out");
        assertTrue(MailboxRules.inFront(1.0, 0.0, 0.0, 1, 0), "east face");
    }

    @Test
    void behindBesideOrFarAwayDoesNot() {
        assertFalse(MailboxRules.inFront(0.0, 0.0, -1.0, 0, 1), "behind the box");
        assertFalse(MailboxRules.inFront(1.5, 0.0, 1.0, 0, 1), "off to the side");
        assertFalse(MailboxRules.inFront(0.0, 0.0, 3.5, 0, 1), "too far out");
        assertFalse(MailboxRules.inFront(0.0, 3.0, 1.0, 0, 1), "on the roof above");
        assertFalse(MailboxRules.inFront(0.0, 0.0, 1.0, 1, 0), "in front of a different face");
    }
}

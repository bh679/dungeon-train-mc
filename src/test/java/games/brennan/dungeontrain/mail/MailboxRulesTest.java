package games.brennan.dungeontrain.mail;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MailboxRulesTest {

    @Test
    void threePressesInsideHalfASecondAreATriple() {
        assertTrue(MailboxRules.isTriplePress(1000, 1150, 1300));
        assertTrue(MailboxRules.isTriplePress(1000, 1200, 1400), "a held button repeats every 200 ms");
        assertTrue(MailboxRules.isTriplePress(1000, 1000, 1010), "bunched");
        assertTrue(MailboxRules.isTriplePress(1000, 1250, 1000 + MailboxRules.TRIPLE_WINDOW_MS), "at the limit");
    }

    @Test
    void slowerPressesAreNot() {
        assertFalse(MailboxRules.isTriplePress(1000, 1250, 1000 + MailboxRules.TRIPLE_WINDOW_MS + 1), "just over");
        assertFalse(MailboxRules.isTriplePress(1000, 1300, 1600), "300 ms apart");
        assertFalse(MailboxRules.isTriplePress(1000, 2700, 4900), "seconds apart");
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

    /** Three 9 x 7 x 7 carriages, the mailbox in the middle one (x 9 to 18). */
    private static boolean inMiddle(double x, double y, double z) {
        return MailboxRules.sameCarriage(x, y, z, 12, 9, 7, 7, 3);
    }

    @Test
    void bellRingsOnlyInTheMailboxsOwnCarriage() {
        assertTrue(inMiddle(13.5, 1, 3.5));
        assertTrue(inMiddle(9.0, 1, 3.5));
        assertTrue(inMiddle(17.99, 1, 3.5));
        assertFalse(inMiddle(8.99, 1, 3.5));
        assertFalse(inMiddle(18.0, 1, 3.5));
    }

    @Test
    void flatbedsRoofAndBesideTheTrainAreInNoCarriage() {
        assertFalse(MailboxRules.sameCarriage(-0.5, 1, 3.5, 2, 9, 7, 7, 3));
        assertFalse(MailboxRules.sameCarriage(27.0, 1, 3.5, 20, 9, 7, 7, 3));
        assertFalse(inMiddle(13.5, 7, 3.5));
        assertFalse(inMiddle(13.5, -1, 3.5));
        assertFalse(inMiddle(13.5, 1, -0.5));
        assertFalse(inMiddle(13.5, 1, 7.0));
    }
}

package games.brennan.dungeontrain.perks.effects.builder;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Drift Gift Repaid's fair-play rules: pay once, cap a life, settle what the payer holds. */
class DriftGiftRulesTest {

    private static final long CAP = DriftGiftPayout.LIFE_CAP_SIXTEENTHS;

    @Test
    void aFreshStackIsPayable() {
        assertTrue(DriftGiftRules.payable(false, false));
    }

    @Test
    void aMarkedStackIsNeverPaidAgain() {
        assertFalse(DriftGiftRules.payable(true, false));
    }

    @Test
    void aContainerWithContentsIsNotPaid() {
        assertFalse(DriftGiftRules.payable(false, true));
    }

    @Test
    void capCoversTheWholeStackWhileThereIsRoom() {
        assertEquals(64, DriftGiftRules.itemsPayable(0, CAP, 5, 64));
    }

    @Test
    void capPaysOnlyTheItemsItStillCovers() {
        // 20 sixteenths of allowance left, 6 per item: three items.
        assertEquals(3, DriftGiftRules.itemsPayable(CAP - 20, CAP, 6, 64));
    }

    @Test
    void capReachedPaysNothing() {
        assertEquals(0, DriftGiftRules.itemsPayable(CAP, CAP, 1, 64));
        assertEquals(0, DriftGiftRules.itemsPayable(CAP + 50, CAP, 1, 64));
    }

    @Test
    void worthlessItemsAreNeverPaid() {
        assertEquals(0, DriftGiftRules.itemsPayable(0, CAP, 0, 64));
    }

    @Test
    void paidLoopCannotExceedTheCap() {
        // Gift a stack, take it back (charged), repeat: the net total never leaves [0, cap].
        long life = 0;
        for (int i = 0; i < 100; i++) {
            int paid = DriftGiftRules.itemsPayable(life, CAP, 7, 64);
            life = DriftGiftRules.afterPay(life, 7L * paid);
            assertTrue(life <= CAP);
            life = DriftGiftRules.afterCharge(life, 7L * paid);
            assertEquals(0, life);
        }
    }

    @Test
    void chargeNeverDrivesTheLifeTotalBelowZero() {
        assertEquals(0, DriftGiftRules.afterCharge(10, 50));
    }

    @Test
    void onlyTheSameStackMayGoOntoAPaidStack() {
        assertTrue(DriftGiftRules.mayPlaceOnto(true, true));
        assertFalse(DriftGiftRules.mayPlaceOnto(true, false));
        assertTrue(DriftGiftRules.mayPlaceOnto(false, false));
    }

    @Test
    void aCarriedContainerOnAPaidStackIsRefused() {
        assertTrue(DriftGiftRules.refuseClick(true, true));
        assertFalse(DriftGiftRules.refuseClick(true, false));
        assertFalse(DriftGiftRules.refuseClick(false, true));
    }

    @Test
    void settleChargesThePayerOrDropsWhenTheyCannotPay() {
        assertEquals(DriftGiftRules.Settle.CHARGE, DriftGiftRules.settle(true, true));
        assertEquals(DriftGiftRules.Settle.DROP, DriftGiftRules.settle(true, false));
    }

    @Test
    void someoneElsesPaidGiftIsLeftMarked() {
        assertEquals(DriftGiftRules.Settle.KEEP, DriftGiftRules.settle(false, true));
        assertEquals(DriftGiftRules.Settle.KEEP, DriftGiftRules.settle(false, false));
    }
}

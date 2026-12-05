package games.brennan.dungeontrain.cheat;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class HoldBookTest {

    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();

    @Test
    void holdRunsOutAtItsDeadline() {
        HoldBook book = new HoldBook();
        book.hold(A, HoldBook.Reason.RESCUE, 100, 1000);
        assertTrue(book.isHeld(A, 1099));
        assertFalse(book.isHeld(A, 1100));
    }

    @Test
    void holdNeverOutlastsItsReasonsCap() {
        HoldBook book = new HoldBook();
        book.hold(A, HoldBook.Reason.RESCUE, Integer.MAX_VALUE, 0);
        assertTrue(book.isHeld(A, HoldBook.Reason.RESCUE.maxTicks - 1));
        assertFalse(book.isHeld(A, HoldBook.Reason.RESCUE.maxTicks));
    }

    @Test
    void everyCapIsMinutesNotALife() {
        for (HoldBook.Reason reason : HoldBook.Reason.values()) {
            assertTrue(reason.maxTicks <= 20 * 60 * 5, reason + " may hold for " + reason.maxTicks + " ticks");
        }
    }

    @Test
    void releasingOneReasonKeepsAnother() {
        HoldBook book = new HoldBook();
        book.hold(A, HoldBook.Reason.INTRO, 500, 0);
        book.hold(A, HoldBook.Reason.PLACEMENT, 500, 0);
        book.release(A, HoldBook.Reason.INTRO);
        assertTrue(book.isHeld(A, 10));
        book.release(A, HoldBook.Reason.PLACEMENT);
        assertFalse(book.isHeld(A, 10));
    }

    @Test
    void forgetDropsEveryReasonForThatPlayerOnly() {
        HoldBook book = new HoldBook();
        book.hold(A, HoldBook.Reason.INTRO, 500, 0);
        book.hold(A, HoldBook.Reason.RESCUE, 100, 0);
        book.hold(B, HoldBook.Reason.RESCUE, 100, 0);
        book.forget(A);
        assertFalse(book.isHeld(A, 10));
        assertTrue(book.isHeld(B, 10));
    }

    @Test
    void expireEmptiesTheBook() {
        HoldBook book = new HoldBook();
        book.hold(A, HoldBook.Reason.RESCUE, 100, 0);
        book.hold(B, HoldBook.Reason.PLACEMENT, 300, 0);
        book.expire(100);
        assertFalse(book.isEmpty());
        book.expire(300);
        assertTrue(book.isEmpty());
    }
}

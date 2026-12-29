package games.brennan.dungeontrain.archivebot.archive;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArchiveResetEventsTest {

    /** 40 points used: the price is 4 Cosmic Apples. */
    private static final int USED = 40;

    private static ArchiveRecord with(ArchiveResetPrice price, ArchiveProgram... unlocked) {
        Set<String> ids = new java.util.HashSet<>();
        for (ArchiveProgram p : unlocked) ids.add(p.id());
        return new ArchiveRecord(ids, Map.of(), Map.of(), ArchivePrintRequest.NONE, 0, 0, price, 0);
    }

    private static ArchiveRecord open(int applesPaid) {
        return with(new ArchiveResetPrice(0, applesPaid, List.of()), ArchiveProgram.RESET_PERKS);
    }

    private static ArchiveRecord ready() {
        return with(ArchiveResetPrice.NONE, ArchiveProgram.RESET_PERKS.prerequisites().toArray(ArchiveProgram[]::new));
    }

    @Test
    void freePlayAndEmptyHandsGiveNothing() {
        assertEquals(0, ArchiveResetEvents.applesTaken(open(0), true, USED, 8, 1));
        assertEquals(0, ArchiveResetEvents.applesTaken(open(0), false, USED, 0, 1));
        assertEquals(0, ArchiveResetEvents.applesTaken(open(0), false, USED, -1, 1));
    }

    @Test
    void aLockedProgramTakesNoApples() {
        assertEquals(0, ArchiveResetEvents.applesTaken(ArchiveRecord.EMPTY, false, USED, 8, 1));
    }

    @Test
    void anOpenProgramTakesWhatThePriceStillWants() {
        assertEquals(4, ArchiveResetEvents.applesTaken(open(0), false, USED, 8, 1));
        assertEquals(3, ArchiveResetEvents.applesTaken(open(0), false, USED, 3, 1));
        assertEquals(1, ArchiveResetEvents.applesTaken(open(3), false, USED, 8, 1));
        assertEquals(0, ArchiveResetEvents.applesTaken(open(4), false, USED, 8, 1));
        assertEquals(0, ArchiveResetEvents.applesTaken(open(0), false, 0, 8, 1));
    }

    @Test
    void aBookedResetTakesNoMoreApples() {
        ArchiveRecord booked = with(new ArchiveResetPrice(1, 0, List.of(), true), ArchiveProgram.RESET_PERKS);
        assertEquals(0, ArchiveResetEvents.applesTaken(booked, false, USED, 8, 1));
    }

    @Test
    void onlyADeathOnTheRecordCarriesOutABookedReset() {
        assertTrue(ArchiveResetEvents.resetsOnDeath(true, false, true));
        assertFalse(ArchiveResetEvents.resetsOnDeath(true, true, true), "Free Play keeps its own perks: the booking waits");
        assertFalse(ArchiveResetEvents.resetsOnDeath(false, false, true));
        assertFalse(ArchiveResetEvents.resetsOnDeath(false, true, true));
    }

    @Test
    void aDeathWithPerksOffLeavesTheResetBooked() {
        assertFalse(ArchiveResetEvents.resetsOnDeath(true, false, false), "nothing can be cleared: the booking waits");
        assertFalse(ArchiveResetEvents.resetsOnDeath(true, true, false));
    }

    @Test
    void onlyALivingPlayerInPlayBooksAReset() {
        assertTrue(ArchiveResetEvents.canBook(true, false));
        assertFalse(ArchiveResetEvents.canBook(false, false), "dead");
        assertFalse(ArchiveResetEvents.canBook(true, true), "in the room the death screen carries on in");
        assertFalse(ArchiveResetEvents.canBook(false, true));
    }

    /** The whole price for {@link #USED} points: 4 apples and one book, all handed in. */
    private static ArchiveResetPrice paidInFull() {
        return new ArchiveResetPrice(0, 4, List.of(new ArchiveResetPrice.Slot(ArchiveResetItem.ANY, 1, 1)));
    }

    @Test
    void aPaidPriceBooksTheResetAndIsSpent() {
        ArchiveRecord before = with(paidInFull(), ArchiveProgram.RESET_PERKS);
        ArchiveRecord booked = ArchiveResetEvents.bookedRecord(before, false, USED).orElseThrow();
        assertTrue(booked.reset().booked());
        assertEquals(0, booked.reset().apples(), "the apples are spent");
        assertTrue(booked.reset().slots().isEmpty(), "the list is spent");
        assertEquals(before.programs(), booked.programs());
    }

    @Test
    void applesOverThePriceAreKeptWhenBooking() {
        ArchiveResetPrice over = new ArchiveResetPrice(0, 9, paidInFull().slots());
        ArchiveRecord booked =
            ArchiveResetEvents.bookedRecord(with(over, ArchiveProgram.RESET_PERKS), false, USED).orElseThrow();
        assertEquals(5, booked.reset().apples());
    }

    @Test
    void nothingIsBookedUntilTheWholePriceIsPaid() {
        ArchiveResetPrice noBook = new ArchiveResetPrice(0, 4, List.of(new ArchiveResetPrice.Slot(ArchiveResetItem.ANY, 1, 0)));
        assertTrue(ArchiveResetEvents.bookedRecord(with(noBook, ArchiveProgram.RESET_PERKS), false, USED).isEmpty());
        ArchiveResetPrice shortApples = new ArchiveResetPrice(0, 3, paidInFull().slots());
        assertTrue(ArchiveResetEvents.bookedRecord(with(shortApples, ArchiveProgram.RESET_PERKS), false, USED).isEmpty());
        assertTrue(ArchiveResetEvents.bookedRecord(with(paidInFull(), ArchiveProgram.RESET_PERKS), false, 0).isEmpty(),
            "no points used: nothing to reset");
    }

    @Test
    void aLockedProgramOrFreePlayBooksNothing() {
        assertTrue(ArchiveResetEvents.bookedRecord(with(paidInFull()), false, USED).isEmpty(), "locked");
        assertTrue(ArchiveResetEvents.bookedRecord(with(paidInFull(), ArchiveProgram.RESET_PERKS), true, USED).isEmpty(),
            "Free Play never books");
    }

    @Test
    void aBookedResetCannotBeBookedTwice() {
        ArchiveRecord booked = ArchiveResetEvents
            .bookedRecord(with(paidInFull(), ArchiveProgram.RESET_PERKS), false, USED).orElseThrow();
        assertTrue(ArchiveResetEvents.bookedRecord(booked, false, USED).isEmpty());
    }

    @Test
    void theResetClearsTheBookingOnceNoPointsAreUsed() {
        ArchiveRecord booked = ArchiveResetEvents
            .bookedRecord(with(new ArchiveResetPrice(0, 9, paidInFull().slots()), ArchiveProgram.RESET_PERKS), false, USED)
            .orElseThrow();
        ArchiveRecord after = ArchiveResetEvents.afterReset(booked, 0).orElseThrow();
        assertFalse(after.reset().booked());
        assertEquals(5, after.reset().apples(), "kept apples carry to the next price");
        assertTrue(after.reset().resets() > booked.reset().resets(), "newer than the booked copy");
        assertTrue(ArchiveResetEvents.bookedRecord(after, false, USED).isEmpty(), "the next reset has its own price");
    }

    @Test
    void theBookingStaysWhilePointsAreStillUsed() {
        ArchiveRecord booked = ArchiveResetEvents
            .bookedRecord(with(paidInFull(), ArchiveProgram.RESET_PERKS), false, USED).orElseThrow();
        assertTrue(ArchiveResetEvents.afterReset(booked, 1).isEmpty());
        assertTrue(booked.reset().booked());
    }

    @Test
    void aRecordWithNothingBookedIsLeftAlone() {
        ArchiveRecord plain = open(2);
        assertEquals(plain.reset(), ArchiveResetEvents.afterReset(plain, 0).orElseThrow().reset());
    }

    @Test
    void aReadyProgramTakesAtLeastOneToUnlock() {
        assertEquals(1, ArchiveResetEvents.applesTaken(ready(), false, 0, 8, 1));
        assertEquals(4, ArchiveResetEvents.applesTaken(ready(), false, USED, 8, 1));
        assertEquals(2, ArchiveResetEvents.applesTaken(ready(), false, USED, 2, 1));
    }

    @Test
    void aBiteCountsAsFiveAndACoreAsTen() {
        assertEquals(1, ArchiveResetEvents.applesTaken(open(0), false, 50, 8, 5), "5 owed: one Bite fits exactly");
        assertEquals(1, ArchiveResetEvents.applesTaken(open(1), false, USED, 8, 5), "3 owed: one Bite, 2 over");
        assertEquals(3, ArchiveResetEvents.applesTaken(open(0), false, 120, 4, 5), "12 owed: three of four Bites");
        assertEquals(2, ArchiveResetEvents.applesTaken(open(0), false, 120, 8, 10), "12 owed: two Cores");
        assertEquals(1, ArchiveResetEvents.applesTaken(open(0), false, 120, 1, 10), "never more than is held");
        assertEquals(1, ArchiveResetEvents.applesTaken(open(3), false, USED, 8, 10), "1 owed: one Core, 9 over");
    }

    @Test
    void higherApplesAreRefusedWhereCosmicApplesAre() {
        assertEquals(0, ArchiveResetEvents.applesTaken(open(4), false, USED, 8, 5), "nothing owed");
        assertEquals(0, ArchiveResetEvents.applesTaken(open(9), false, USED, 8, 10), "already over the price");
        assertEquals(0, ArchiveResetEvents.applesTaken(open(0), true, USED, 8, 5), "Free Play never pays");
        assertEquals(0, ArchiveResetEvents.applesTaken(ArchiveRecord.EMPTY, false, USED, 8, 10), "locked");
        ArchiveRecord booked = with(new ArchiveResetPrice(1, 0, List.of(), true), ArchiveProgram.RESET_PERKS);
        assertEquals(0, ArchiveResetEvents.applesTaken(booked, false, USED, 8, 5));
        assertEquals(0, ArchiveResetEvents.applesTaken(open(0), false, USED, 8, 0), "not a perk apple");
    }

    @Test
    void oneHigherAppleUnlocksAReadyProgram() {
        assertEquals(1, ArchiveResetEvents.applesTaken(ready(), false, 0, 8, 5));
        assertEquals(1, ArchiveResetEvents.applesTaken(ready(), false, USED, 8, 10));
        assertEquals(3, ArchiveResetEvents.applesTaken(ready(), false, 120, 8, 5));
    }
}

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
        return new ArchiveRecord(ids, Map.of(), Map.of(), ArchivePrintRequest.NONE, 0, 0, price);
    }

    private static ArchiveRecord open(int applesPaid) {
        return with(new ArchiveResetPrice(0, applesPaid, List.of()), ArchiveProgram.RESET_PERKS);
    }

    private static ArchiveRecord ready() {
        return with(ArchiveResetPrice.NONE, ArchiveProgram.RESET_PERKS.prerequisites().toArray(ArchiveProgram[]::new));
    }

    @Test
    void freePlayAndEmptyHandsGiveNothing() {
        assertEquals(0, ArchiveResetEvents.applesTaken(open(0), true, USED, 8));
        assertEquals(0, ArchiveResetEvents.applesTaken(open(0), false, USED, 0));
        assertEquals(0, ArchiveResetEvents.applesTaken(open(0), false, USED, -1));
    }

    @Test
    void aLockedProgramTakesNoApples() {
        assertEquals(0, ArchiveResetEvents.applesTaken(ArchiveRecord.EMPTY, false, USED, 8));
    }

    @Test
    void anOpenProgramTakesWhatThePriceStillWants() {
        assertEquals(4, ArchiveResetEvents.applesTaken(open(0), false, USED, 8));
        assertEquals(3, ArchiveResetEvents.applesTaken(open(0), false, USED, 3));
        assertEquals(1, ArchiveResetEvents.applesTaken(open(3), false, USED, 8));
        assertEquals(0, ArchiveResetEvents.applesTaken(open(4), false, USED, 8));
        assertEquals(0, ArchiveResetEvents.applesTaken(open(0), false, 0, 8));
    }

    @Test
    void aBookedResetTakesNoMoreApples() {
        ArchiveRecord booked = with(new ArchiveResetPrice(1, 0, List.of(), true), ArchiveProgram.RESET_PERKS);
        assertEquals(0, ArchiveResetEvents.applesTaken(booked, false, USED, 8));
    }

    @Test
    void onlyADeathOnTheRecordCarriesOutABookedReset() {
        assertTrue(ArchiveResetEvents.resetsOnDeath(true, false));
        assertFalse(ArchiveResetEvents.resetsOnDeath(true, true), "Free Play keeps its own perks: the booking waits");
        assertFalse(ArchiveResetEvents.resetsOnDeath(false, false));
        assertFalse(ArchiveResetEvents.resetsOnDeath(false, true));
    }

    @Test
    void aReadyProgramTakesAtLeastOneToUnlock() {
        assertEquals(1, ArchiveResetEvents.applesTaken(ready(), false, 0, 8));
        assertEquals(4, ArchiveResetEvents.applesTaken(ready(), false, USED, 8));
        assertEquals(2, ArchiveResetEvents.applesTaken(ready(), false, USED, 2));
    }
}

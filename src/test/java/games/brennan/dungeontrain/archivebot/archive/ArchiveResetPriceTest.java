package games.brennan.dungeontrain.archivebot.archive;

import games.brennan.dungeontrain.archivebot.archive.ArchiveResetPrice.Line;
import games.brennan.dungeontrain.archivebot.archive.ArchiveResetPrice.Slot;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static games.brennan.dungeontrain.archivebot.archive.ArchiveResetItem.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArchiveResetPriceTest {

    @TempDir
    Path dir;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @AfterEach
    void reset() {
        ArchiveStore.resetForTests();
    }

    private static ArchiveResetPrice of(Slot... slots) {
        return new ArchiveResetPrice(0, 0, List.of(slots));
    }

    @Test
    void priceIsATenthInApplesAndAFortiethInBooks() {
        int[][] expected = {{0, 0, 0}, {1, 1, 1}, {20, 2, 1}, {40, 4, 1}, {41, 5, 2}, {60, 6, 2}, {122, 13, 4}, {555, 56, 14}};
        for (int[] e : expected) {
            assertEquals(e[1], ArchiveResetPrice.applesFor(e[0]), e[0] + " points: apples");
            assertEquals(e[2], ArchiveResetPrice.booksFor(e[0]), e[0] + " points: books");
        }
    }

    @Test
    void repeatsShareOneLine() {
        ArchiveResetPrice p = of(new Slot(QUILL, 1, 0), new Slot(PAPER, 40, 5), new Slot(QUILL, 6, 0), new Slot(QUILL, 1, 1));
        assertEquals(List.of(new Line(QUILL, 8, 1), new Line(PAPER, 40, 5)), p.lines(160));
        assertEquals(1, p.booksDone(160));
    }

    @Test
    void aStackFillsEverySlotOfItsLineAndNoMore() {
        ArchiveResetPrice p = of(new Slot(PAPER, 40, 0), new Slot(START, 1, 0), new Slot(PAPER, 50, 0));
        ArchiveResetPrice some = p.withItem(PAPER, 64, 120);
        assertEquals(26, some.wanted(PAPER, 120));
        assertEquals(1, some.booksDone(120));
        ArchiveResetPrice all = some.withItem(PAPER, 64, 120);
        assertEquals(0, all.wanted(PAPER, 120));
        assertEquals(2, all.booksDone(120));
        assertSame(all, all.withItem(PAPER, 64, 120));
    }

    @Test
    void usingMorePointsOnlyAddsToTheList() {
        RandomSource random = RandomSource.create(7);
        ArchiveResetPrice few = ArchiveResetPrice.NONE.withSlotsFor(80, random).withApples(3);
        ArchiveResetPrice more = few.withSlotsFor(400, random);
        assertEquals(10, more.slots().size());
        assertEquals(few.slots(), more.slots().subList(0, 2));
        assertEquals(3, more.apples());
        assertSame(more, more.withSlotsFor(40, random));
        assertEquals(1, more.lines(40).size());
    }

    @Test
    void aListLongerThanThePriceKeepsWhatWasHandedIn() {
        RandomSource random = RandomSource.create(7);
        ArchiveResetPrice old = of(new Slot(START, 1, 0), new Slot(PAPER, 40, 5), new Slot(NOTE, 1, 0), new Slot(TALLY, 1, 1));
        ArchiveResetPrice now = old.withSlotsFor(80, random);
        assertEquals(List.of(new Slot(TALLY, 1, 1), new Slot(PAPER, 40, 5), new Slot(START, 1, 0), new Slot(NOTE, 1, 0)),
            now.slots());
        assertEquals(1, now.booksDone(80));
        assertSame(now, now.withSlotsFor(80, random));
        assertTrue(now.withItem(PAPER, 35, 80).withApples(8).paid(80));
    }

    @Test
    void paidNeedsEveryAppleAndBook() {
        ArchiveResetPrice p = of(new Slot(TALLY, 1, 0));
        assertFalse(p.withApples(4).paid(40));
        assertFalse(p.withItem(TALLY, 1, 40).withApples(3).paid(40));
        assertTrue(p.withItem(TALLY, 1, 40).withApples(4).paid(40));
        assertFalse(p.withItem(TALLY, 1, 40).withApples(4).paid(80), "more points used, more to pay");
        assertFalse(ArchiveResetPrice.NONE.paid(0), "nothing to reset");
    }

    @Test
    void rolledSlotsCanBeEveryKindAndAlwaysFinish() {
        ArchiveResetPrice p = ArchiveResetPrice.NONE.withSlotsFor(40 * 2000, RandomSource.create(1));
        for (ArchiveResetItem item : ArchiveResetItem.values()) {
            assertTrue(p.wanted(item, 80000) > 0, item + " never asked for");
            p = p.withItem(item, Integer.MAX_VALUE, 80000);
        }
        assertEquals(2000, p.booksDone(80000));
    }

    @Test
    void aBookFillsItsOwnKindBeforeAnySignedBook() {
        assertEquals(List.of(TALLY, ANY), ArchiveResetBooks.signed(false, true, false, false, false));
        assertEquals(List.of(ANY), ArchiveResetBooks.signed(false, false, false, false, false));
    }

    @Test
    void applesUnlockThenCountAndExtrasAreRefused() {
        ArchiveRecord fresh = ArchiveRecord.EMPTY;
        assertEquals(0, ArchiveResetEvents.applesTaken(fresh, false, 120, 8, 1), "nothing unlocked yet");
        assertEquals(0, ArchiveResetEvents.applesTaken(fresh.withUnlock(ArchiveProgram.LIFE_STATS), false, 120, 8, 1),
            "My books comes first");
        ArchiveRecord life = fresh.withUnlock(ArchiveProgram.LIFE_STATS).withUnlock(ArchiveProgram.MY_STATS)
            .withUnlock(ArchiveProgram.LEADERBOARDS).withUnlock(ArchiveProgram.MY_BOOKS);
        assertEquals(8, ArchiveResetEvents.applesTaken(life, false, 120, 8, 1));
        assertEquals(1, ArchiveResetEvents.applesTaken(life, false, 0, 8, 1), "one apple unlocks it");
        assertEquals(0, ArchiveResetEvents.applesTaken(life, true, 120, 8, 1), "Free Play never pays");
        ArchiveRecord open = life.withUnlock(ArchiveProgram.RESET_PERKS)
            .withResetPrice(ArchiveResetPrice.NONE.withApples(8));
        assertEquals(4, ArchiveResetEvents.applesTaken(open, false, 120, 8, 1));
        assertEquals(0, ArchiveResetEvents.applesTaken(open.withResetPrice(open.reset().withApples(4)), false, 120, 8, 1));
    }

    @Test
    void progressIsSaved() {
        ArchiveStore.useDirectoryForTests(dir);
        UUID id = UUID.randomUUID();
        ArchiveResetPrice p = new ArchiveResetPrice(2, 5, List.of(new Slot(PAPER, 48, 20), new Slot(NOTE, 1, 1)));
        ArchiveStore.save(id, ArchiveRecord.EMPTY.withResetPrice(p));
        ArchiveStore.useDirectoryForTests(dir);
        assertEquals(p, ArchiveStore.read(id).reset());
    }

    @Test
    void aFileFromBeforeResetsStillLoads() throws Exception {
        ArchiveStore.useDirectoryForTests(dir);
        UUID id = UUID.randomUUID();
        Files.writeString(dir.resolve(id + ".archive.json"), "{\"unlocks\":[\"life_stats\"],\"sorts\":{},\"earned\":3}");
        ArchiveRecord r = ArchiveStore.read(id);
        assertEquals(ArchiveResetPrice.NONE, r.reset());
        assertEquals(3, r.earned());
    }

    @Test
    void aSpentPriceNeverComesBack() {
        ArchiveStore.useDirectoryForTests(dir);
        UUID id = UUID.randomUUID();
        ArchiveRecord paid = ArchiveStore.save(id,
            ArchiveRecord.EMPTY.withResetPrice(of(new Slot(TALLY, 1, 1)).withApples(4)));
        ArchiveStore.save(id, paid.withResetPrice(paid.reset().withBooked(40)));
        ArchiveResetPrice booked = new ArchiveResetPrice(1, 0, List.of(), true, 40);
        assertEquals(booked, ArchiveStore.read(id).reset());
        ArchiveStore.save(id, paid);
        assertEquals(booked, ArchiveStore.read(id).reset());
        ArchiveStore.save(id, ArchiveStore.read(id).union(new ArchiveRecord(java.util.Set.of("my_stats"), java.util.Map.of())));
        assertEquals(booked, ArchiveStore.read(id).reset());
        ArchiveStore.save(id, ArchiveStore.read(id).withResetPrice(booked.afterDeath()));
        ArchiveStore.save(id, paid.withResetPrice(booked));
        assertEquals(new ArchiveResetPrice(2, 0, List.of()), ArchiveStore.read(id).reset());
    }

    @Test
    void aBookedResetAsksForNothingUntilTheDeath() {
        ArchiveResetPrice paid = of(new Slot(TALLY, 1, 1)).withApples(4);
        assertTrue(paid.paid(40));
        ArchiveResetPrice booked = paid.withBooked(40);
        assertTrue(booked.booked());
        assertFalse(booked.paid(40));
        assertEquals(0, booked.applesWanted(40));
        assertEquals(0, booked.wanted(TALLY, 40));
        assertSame(booked, booked.withSlotsFor(40, RandomSource.create(1)));
        assertTrue(booked.lines(40).isEmpty());

        ArchiveResetPrice after = booked.afterDeath();
        assertFalse(after.booked());
        assertEquals(booked.resets() + 1, after.resets());
        assertEquals(4, after.applesWanted(40));
        assertSame(paid, paid.afterDeath());
    }

    @Test
    void aBookedResetIsSavedAndWinsATie() {
        ArchiveStore.useDirectoryForTests(dir);
        UUID id = UUID.randomUUID();
        ArchiveResetPrice booked = new ArchiveResetPrice(3, 0, List.of(), true);
        ArchiveStore.save(id, ArchiveRecord.EMPTY.withResetPrice(booked));
        ArchiveStore.useDirectoryForTests(dir);
        assertEquals(booked, ArchiveStore.read(id).reset());

        ArchiveResetPrice plain = new ArchiveResetPrice(3, 0, List.of());
        assertSame(booked, booked.newerOf(plain));
        assertSame(booked, plain.newerOf(booked));
    }

    @Test
    void applesOverThePriceAreKeptForTheNextReset() {
        ArchiveResetPrice over = of(new Slot(TALLY, 1, 1)).withApples(3).withApples(5);
        assertEquals(0, over.applesWanted(40));
        assertTrue(over.paid(40));
        assertEquals(1, over.applesWanted(90), "the extra covers a bigger price first");

        ArchiveResetPrice booked = over.withBooked(40);
        assertEquals(4, booked.apples(), "8 counted, 4 spent");
        assertEquals(0, booked.applesWanted(40), "booked: nothing asked for");

        ArchiveResetPrice after = booked.afterDeath();
        assertEquals(4, after.apples());
        assertEquals(0, after.applesWanted(40));
        assertEquals(2, after.applesWanted(60));
        assertFalse(after.paid(40), "the books are still owed");
    }

    @Test
    void keptApplesSurviveAnOlderCopy() {
        ArchiveResetPrice over = of(new Slot(TALLY, 1, 1)).withApples(8);
        ArchiveResetPrice after = over.withBooked(40).afterDeath();
        assertSame(after, after.newerOf(over));
        assertSame(after, over.newerOf(after));
        assertSame(after, after.newerOf(new ArchiveResetPrice(after.resets(), 0, List.of())), "a blank copy on a tie");
    }

    @Test
    void anExactPaymentKeepsNothing() {
        ArchiveResetPrice exact = of(new Slot(TALLY, 1, 1)).withApples(4);
        assertEquals(0, exact.withBooked(40).apples());
        assertEquals(0, exact.withBooked(40).afterDeath().apples());
        assertEquals(0, exact.withBooked(400).apples(), "never below zero");
    }

    @Test
    void aBookingRemembersThePointsItPaidFor() {
        ArchiveResetPrice booked = of(new Slot(TALLY, 1, 1)).withApples(4).withBooked(40);
        assertEquals(40, booked.bookedFor());
        assertFalse(booked.coversMoreThanPaid(40));
        assertFalse(booked.coversMoreThanPaid(12), "fewer points used than paid for is fine");
        assertTrue(booked.coversMoreThanPaid(41));
        assertEquals(0, booked.afterDeath().bookedFor(), "the next price starts clean");
        assertFalse(booked.afterDeath().coversMoreThanPaid(500));
    }

    @Test
    void aBookingThatDoesNotSayWhatItPaidForNeverCoversMore() {
        ArchiveResetPrice old = new ArchiveResetPrice(1, 0, List.of(), true);
        assertEquals(0, old.bookedFor());
        assertFalse(old.coversMoreThanPaid(500));
        assertEquals(0, new ArchiveResetPrice(1, 0, List.of(), false, 40).bookedFor(), "nothing booked, nothing paid for");
    }

    @Test
    void whatABookingPaidForIsSavedAndNeverDropped() {
        ArchiveStore.useDirectoryForTests(dir);
        UUID id = UUID.randomUUID();
        ArchiveResetPrice booked = new ArchiveResetPrice(3, 0, List.of(), true, 40);
        ArchiveStore.save(id, ArchiveRecord.EMPTY.withResetPrice(booked));
        ArchiveStore.useDirectoryForTests(dir);
        assertEquals(40, ArchiveStore.read(id).reset().bookedFor());

        ArchiveResetPrice unsaid = new ArchiveResetPrice(3, 0, List.of(), true);
        assertSame(booked, booked.newerOf(unsaid));
        assertSame(booked, unsaid.newerOf(booked));
    }
}

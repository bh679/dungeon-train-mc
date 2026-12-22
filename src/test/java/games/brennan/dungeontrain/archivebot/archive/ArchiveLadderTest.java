package games.brennan.dungeontrain.archivebot.archive;

import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static games.brennan.dungeontrain.archivebot.archive.ArchiveProgram.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ArchiveLadderTest {

    private static final Set<ArchiveProgram> NONE = EnumSet.noneOf(ArchiveProgram.class);

    @Test
    void onlyLifeStatsIsReadyAtFirst() {
        assertEquals(ArchiveLadder.State.READY, ArchiveLadder.state(LIFE_STATS, NONE));
        assertEquals(ArchiveLadder.State.LOCKED, ArchiveLadder.state(MY_STATS, NONE));
        assertEquals(ArchiveLadder.State.LOCKED, ArchiveLadder.state(BOARD, NONE));
    }

    @Test
    void anyBookUnlocksLifeStatsFirstEvenIfItIsAStatBook() {
        ArchiveBookKind stat = new ArchiveBookKind(true, false, false, false, false);
        assertEquals(Optional.of(LIFE_STATS), ArchiveLadder.unlockFor(stat.qualifies(), NONE));
    }

    @Test
    void leaderboardsNeedMyStatsFirst() {
        Set<ArchiveProgram> life = EnumSet.of(LIFE_STATS);
        ArchiveBookKind tally = new ArchiveBookKind(false, true, false, false, false);
        assertEquals(Optional.empty(), ArchiveLadder.unlockFor(tally.qualifies(), life));
        assertEquals(List.of(MY_STATS), ArchiveLadder.missing(LEADERBOARDS, life));
        ArchiveBookKind stat = new ArchiveBookKind(true, false, false, false, false);
        assertEquals(Optional.of(MY_STATS), ArchiveLadder.unlockFor(stat.qualifies(), life));
        assertEquals(Optional.of(LEADERBOARDS), ArchiveLadder.unlockFor(tally.qualifies(), EnumSet.of(LIFE_STATS, MY_STATS)));
    }

    @Test
    void myBooksNeedsOnlyLeaderboards() {
        assertEquals(List.of(LEADERBOARDS), ArchiveLadder.missing(MY_BOOKS, EnumSet.of(LIFE_STATS, MY_STATS)));
        ArchiveBookKind own = new ArchiveBookKind(false, false, true, true, false);
        assertEquals(Optional.empty(), ArchiveLadder.unlockFor(own.qualifies(), EnumSet.of(LIFE_STATS, MY_STATS)));
        assertEquals(Optional.of(MY_BOOKS),
            ArchiveLadder.unlockFor(own.qualifies(), EnumSet.of(LIFE_STATS, LEADERBOARDS, MY_STATS)));
    }

    @Test
    void oneUnlockPerHandOver() {
        ArchiveBookKind everything = new ArchiveBookKind(true, true, true, true, true);
        Set<ArchiveProgram> life = EnumSet.of(LIFE_STATS);
        assertEquals(Optional.of(MY_STATS), ArchiveLadder.unlockFor(everything.qualifies(), life));
    }

    @Test
    void sortingQualifiesArchiveThenBoard() {
        assertEquals(NONE, ArchiveLadder.qualifiedBySorting(4));
        assertEquals(EnumSet.of(ARCHIVE), ArchiveLadder.qualifiedBySorting(5));
        assertEquals(EnumSet.of(ARCHIVE, BOARD), ArchiveLadder.qualifiedBySorting(50));
    }

    @Test
    void idsRoundTrip() {
        for (ArchiveProgram p : ArchiveProgram.values()) assertEquals(Optional.of(p), ArchiveProgram.byId(p.id()));
        assertEquals(Optional.empty(), ArchiveProgram.byId("nope"));
    }

    @Test
    void heldBackProgramsAreOffTheMenuAndNeverUnlock() {
        org.junit.jupiter.api.Assertions.assertFalse(ArchiveProgram.menu().contains(ArchiveProgram.WIKI));
        java.util.Set<ArchiveProgram> all = java.util.EnumSet.allOf(ArchiveProgram.class);
        java.util.Set<ArchiveProgram> wholeMenu = java.util.EnumSet.copyOf(ArchiveProgram.menu());
        org.junit.jupiter.api.Assertions.assertEquals(java.util.Optional.empty(), ArchiveLadder.unlockFor(all, wholeMenu));
    }

    @Test
    void resetPerksNeedsMyBooks() {
        assertEquals(ArchiveLadder.State.LOCKED, ArchiveLadder.state(RESET_PERKS, NONE));
        assertEquals(ArchiveLadder.State.LOCKED, ArchiveLadder.state(RESET_PERKS, EnumSet.of(LIFE_STATS, MY_STATS, LEADERBOARDS)));
        assertEquals(List.of(MY_BOOKS), ArchiveLadder.missing(RESET_PERKS, EnumSet.of(LIFE_STATS, MY_STATS, LEADERBOARDS)));
        assertEquals(ArchiveLadder.State.READY,
            ArchiveLadder.state(RESET_PERKS, EnumSet.of(LIFE_STATS, MY_STATS, LEADERBOARDS, MY_BOOKS)));
    }

    @Test
    void menuIsInUnlockOrder() {
        java.util.List<ArchiveProgram> menu = ArchiveProgram.menu();
        assertEquals(ArchiveProgram.LIFE_STATS, menu.get(0));
        for (ArchiveProgram p : menu) {
            for (ArchiveProgram pre : p.prerequisites()) {
                org.junit.jupiter.api.Assertions.assertTrue(menu.indexOf(pre) < menu.indexOf(p), pre + " before " + p);
            }
        }
    }
}

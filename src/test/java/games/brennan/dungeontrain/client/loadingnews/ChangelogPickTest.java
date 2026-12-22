package games.brennan.dungeontrain.client.loadingnews;

import games.brennan.dungeontrain.client.version.compare.ChangelogLedger;
import games.brennan.dungeontrain.client.version.compare.FullSemver;
import games.brennan.dungeontrain.client.version.compare.LedgerEntry;
import games.brennan.dungeontrain.config.LoadingChangelogMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChangelogPickTest {

    private static FullSemver v(int minor) {
        return new FullSemver(0, minor, 0);
    }

    private static LedgerEntry entry(String id, int released) {
        return new LedgerEntry(id, v(released), "feat", "Title " + id, "Summary " + id, List.of(), Set.of(), v(released));
    }

    // Ledger order as changelog.json has it: oldest merge first.
    private static final ChangelogLedger LEDGER = new ChangelogLedger(List.of(
            entry("a", 10), entry("b", 10), entry("c", 20), entry("d", 30), entry("e", 30)));

    private static PlayedVersions.State played(Integer previous, int seen) {
        return new PlayedVersions.State(Optional.of(v(30)),
                previous == null ? Optional.empty() : Optional.of(v(previous)), seen);
    }

    private static List<String> ids(ChangelogPick p) {
        return p.shown().stream().map(LedgerEntry::id).toList();
    }

    @Test
    @DisplayName("Off never shows the changelog")
    void off_showsNothing() {
        assertTrue(ChangelogPick.pick(LoadingChangelogMode.OFF, LEDGER, played(5, 0), v(30)).isEmpty());
    }

    @Test
    @DisplayName("No ledger downloaded: the stories")
    void noLedger_showsNothing() {
        assertTrue(ChangelogPick.pick(LoadingChangelogMode.ONLY, null, played(5, 0), v(30)).isEmpty());
    }

    @Test
    @DisplayName("On shows the releases after the last version played, oldest first, ledger order within one")
    void on_rangeOldestFirst() {
        ChangelogPick p = ChangelogPick.pick(LoadingChangelogMode.ON, LEDGER, played(10, 0), v(30)).orElseThrow();
        assertEquals(List.of("c", "d", "e"), ids(p));
        assertFalse(p.loop());
        assertEquals(Optional.of(v(10)), p.since());
    }

    @Test
    @DisplayName("On resumes after the changes already shown, and stops once all are")
    void on_resumesThenStops() {
        ChangelogPick p = ChangelogPick.pick(LoadingChangelogMode.ON, LEDGER, played(10, 2), v(30)).orElseThrow();
        assertEquals(List.of("e"), ids(p));
        assertEquals(3, p.entries().size());
        assertTrue(ChangelogPick.pick(LoadingChangelogMode.ON, LEDGER, played(10, 3), v(30)).isEmpty());
    }

    @Test
    @DisplayName("On with no earlier version on record: the stories")
    void on_firstVersion_showsNothing() {
        assertTrue(ChangelogPick.pick(LoadingChangelogMode.ON, LEDGER, played(null, 0), v(30)).isEmpty());
    }

    @Test
    @DisplayName("Only loops the whole range from the start, even once it has all been seen")
    void only_loopsWholeRange() {
        ChangelogPick p = ChangelogPick.pick(LoadingChangelogMode.ONLY, LEDGER, played(10, 3), v(30)).orElseThrow();
        assertEquals(List.of("c", "d", "e"), ids(p));
        assertTrue(p.loop());
    }

    @Test
    @DisplayName("Only with no earlier version: the newest release's own notes")
    void only_firstVersion_newestRelease() {
        ChangelogPick p = ChangelogPick.pick(LoadingChangelogMode.ONLY, LEDGER, played(null, 0), v(25)).orElseThrow();
        assertEquals(List.of("c"), ids(p));
        assertEquals(Optional.empty(), p.since());
    }

    @Test
    @DisplayName("A downgrade has no range: On shows nothing")
    void downgrade_showsNothing() {
        assertTrue(ChangelogPick.pick(LoadingChangelogMode.ON, LEDGER, played(40, 0), v(30)).isEmpty());
    }

    @Test
    @DisplayName("The line is the title, a colon, then the summary")
    void lineText() {
        assertEquals("Title a: Summary a", ChangelogPick.lineText(entry("a", 10)));
        assertEquals("Only", ChangelogPick.lineText(
                new LedgerEntry("x", v(1), "fix", "Only", "", List.of(), Set.of(), v(1))));
    }

    @Test
    @DisplayName("A long change is cut into pages that each fit the story slot, at sentence ends")
    void pages_fitTheSlot() {
        String summary = "The Bonus Blocks perk now also gives blocks in new drifting carriages, and in your own when they come back. "
                + "Drifting carriages you make yourself don't count until your next life. "
                + "A chest you haven't touched is still there after you quit and rejoin.";
        LedgerEntry long_ = new LedgerEntry("x", v(1), "feat", "Bonus Blocks in more carriages", summary, List.of(), Set.of(), v(1));
        List<String> pages = ChangelogPick.pages(long_);
        assertTrue(pages.size() > 1);
        for (String page : pages) assertTrue(page.length() <= ChangelogPick.PAGE_CHARS, page);
        assertEquals(ChangelogPick.lineText(long_), String.join(" ", pages));
        assertEquals(List.of("Title a: Summary a"), ChangelogPick.pages(entry("a", 10)));
    }

    @Test
    @DisplayName("A change counts as seen only once its last page has had its time")
    void entriesDone_waitsForLastPage() {
        int[] owners = {0, 0, 1, 2, 2};
        assertEquals(0, LoadingChangelog.entriesDone(1, owners, 3));
        assertEquals(1, LoadingChangelog.entriesDone(2, owners, 3));
        assertEquals(2, LoadingChangelog.entriesDone(4, owners, 3));
        assertEquals(3, LoadingChangelog.entriesDone(5, owners, 3));
    }
}

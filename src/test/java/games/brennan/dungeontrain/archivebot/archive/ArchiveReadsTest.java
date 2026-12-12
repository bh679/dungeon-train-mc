package games.brennan.dungeontrain.archivebot.archive;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArchiveReadsTest {

    @TempDir
    Path dir;

    @AfterEach
    void reset() {
        ArchiveReadsStore.resetForTests();
        ArchiveBookLookup.clearForTests();
    }

    private static ArchiveRead read(String key, long at) {
        return new ArchiveRead(key, "random", key, "Title " + key, "Author",
            new ArchiveRead.Rebuild(ArchiveRead.Rebuild.Kind.RANDOM, key, 0, 1), at);
    }

    @Test
    void newestFirstOneRowPerKeyAndARereadKeepsTheFirst() {
        ArchiveReads r = ArchiveReads.EMPTY.with(read("a", 10)).with(read("b", 20)).with(read("a", 30));
        assertEquals(List.of("b", "a"), r.rows().stream().map(ArchiveRead::key).toList());
        assertEquals(10, r.find("a").firstRead());
    }

    @Test
    void capDropsTheOldest() {
        ArchiveReads r = ArchiveReads.EMPTY;
        for (int i = 0; i <= ArchiveReads.CAP; i++) r = r.with(read("k" + i, i));
        assertEquals(ArchiveReads.CAP, r.rows().size());
        assertFalse(r.has("k0"));
        assertTrue(r.has("k" + ArchiveReads.CAP));
    }

    @Test
    void backfilledRowsGetTheirTitleOnceAndUnionKeepsIt() {
        ArchiveRead blank = new ArchiveRead("shared:5", "shared", "5", "", "", ArchiveRead.Rebuild.NONE, 0);
        ArchiveReads r = ArchiveReads.EMPTY.with(blank).withText("shared:5", "Found Notes", "Corin");
        assertEquals("Found Notes", r.find("shared:5").title());
        assertSame(r, r.withText("shared:5", "Other", "X"), "a known title is never replaced");
        ArchiveReads merged = ArchiveReads.EMPTY.with(blank).union(r);
        assertEquals("Found Notes", merged.find("shared:5").title());
        assertFalse(merged.find("shared:5").printable());
    }

    @Test
    void storeRoundTripsEveryField() {
        ArchiveReadsStore.useDirectoryForTests(dir);
        UUID id = UUID.randomUUID();
        ArchiveRead letter = new ArchiveRead("letter:story:2", "narrative", "story#2", "Dear you", "Mara",
            new ArchiveRead.Rebuild(ArchiveRead.Rebuild.Kind.LETTER, "story", 2, 1), 5);
        ArchiveReadsStore.save(id, ArchiveReads.EMPTY.with(letter).with(read("b", 9)));
        ArchiveReadsStore.flush();
        ArchiveReads back = ArchiveReadsStore.readFile(dir.resolve(id + ".reads.json"));
        assertEquals(letter, back.find("letter:story:2"));
        assertEquals(2, back.rows().size());
    }

    @Test
    void printPointsComeFromBooksGivenAndNeverGoBelowZero() {
        ArchiveRecord r = ArchiveRecord.EMPTY;
        for (int i = 0; i < 9; i++) r = r.withBookGiven();
        assertEquals(0, r.printPoints());
        assertEquals(1, r.booksToNextPoint());
        assertSame(r, r.withPrint(), "no point, no print");
        r = r.withBookGiven();
        assertEquals(1, r.printPoints());
        r = r.withPrint();
        assertEquals(0, r.printPoints());
        assertEquals(1, r.printed());
        ArchiveRecord stored = ArchiveStore.decode(ArchiveStore.encode(r));
        assertEquals(10, stored.given());
        assertEquals(1, stored.printed());
        ArchiveRecord relay = new ArchiveRecord(Set.of(), Map.of());
        assertEquals(r.given(), relay.union(r).given(), "a union keeps the larger counts");
    }

    @Test
    void variantsOutOfRangeFallBackToTheFirst() {
        assertEquals(1, ArchiveBookRebuild.clamp(List.of("a", "b"), 1));
        assertEquals(0, ArchiveBookRebuild.clamp(List.of("a", "b"), 5));
        assertEquals(0, ArchiveBookRebuild.clamp(List.of("a", "b"), -1));
    }

    @Test
    void lookupAsksForVotableRowsAndFillsTheCache() {
        assertNull(ArchiveBookLookup.body(List.of(
            new ArchiveRead("book:ab", "", "", "Mine", "Me", ArchiveRead.Rebuild.NONE, 1))));
        String body = ArchiveBookLookup.body(List.of(read("a", 1)));
        assertTrue(body.contains("\"type\":\"random\""));
        var texts = ArchiveBookLookup.apply(
            "{\"books\":[{\"type\":\"random\",\"id\":\"a\",\"up\":7},{\"type\":\"shared\",\"id\":\"5\",\"up\":0,\"title\":\"Found\",\"author\":\"Corin\"}]}");
        assertEquals(7, ArchiveBookLookup.upVotes("random", "a"));
        assertEquals(-1, ArchiveBookLookup.upVotes("random", "zzz"));
        assertEquals(List.of(new ArchiveBookLookup.Text("shared:5", "Found", "Corin")), texts);
    }
}

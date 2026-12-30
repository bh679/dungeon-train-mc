package games.brennan.dungeontrain.discord;

import games.brennan.dungeontrain.discord.BugReportOutbox.Entry;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BugReportOutboxTest {

    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    private static Entry entry(String id, UUID owner, long created, int attempts, long next, Boolean dev) {
        return new Entry(id, owner, "P" + id, "Crash", "", "logs/0.1.0/P-0000/" + id, created, attempts, next, dev);
    }

    @Test
    void backoffDoublesFromOneMinuteAndCapsAtFifteen() {
        assertEquals(60_000L, BugReportOutbox.backoffMs(0));
        assertEquals(120_000L, BugReportOutbox.backoffMs(1));
        assertEquals(240_000L, BugReportOutbox.backoffMs(2));
        assertEquals(480_000L, BugReportOutbox.backoffMs(3));
        assertEquals(900_000L, BugReportOutbox.backoffMs(4));
        assertEquals(900_000L, BugReportOutbox.backoffMs(50));
    }

    @Test
    void failedAttemptCountsUpAndPushesNextTry() {
        Entry e = entry("1", A, 0, 0, 0, null).afterFailedAttempt(1_000);
        assertEquals(1, e.attempts());
        assertEquals(1_000 + 60_000L, e.nextAttemptMs());
    }

    @Test
    void appendKeepsOnlyTheNewestEntries() {
        List<Entry> list = List.of();
        for (int i = 0; i < BugReportOutbox.MAX_ENTRIES + 3; i++) {
            list = BugReportOutbox.append(list, entry(String.valueOf(i), A, i, 0, 0, null));
        }
        assertEquals(BugReportOutbox.MAX_ENTRIES, list.size());
        assertEquals("3", list.get(0).id());
    }

    @Test
    void replaceSwapsOrRemovesById() {
        List<Entry> list = List.of(entry("1", A, 0, 0, 0, null), entry("2", A, 0, 0, 0, null));
        assertEquals(List.of("2"), BugReportOutbox.replace(list, "1", null).stream().map(Entry::id).toList());
        Entry swapped = entry("1", A, 0, 5, 0, null);
        assertEquals(5, BugReportOutbox.replace(list, "1", swapped).get(0).attempts());
    }

    @Test
    void nextDuePicksOldestDueEntryOfAnOnlineOwner() {
        long now = 10_000_000;
        List<Entry> list = List.of(
                entry("offline", B, 1, 0, 0, null),
                entry("notYet", A, 2, 0, now + 1, null),
                entry("expired", A, now - BugReportOutbox.MAX_AGE_MS - 1, 0, 0, null),
                entry("due", A, 4, 0, now, null),
                entry("alsoDue", A, 5, 0, 0, null));
        Set<UUID> online = Set.of(A);
        assertEquals("due", BugReportOutbox.nextDue(list, online::contains, now).orElseThrow().id());
        assertTrue(BugReportOutbox.nextDue(list, u -> false, now).isEmpty());
    }

    @Test
    void expiredOnlyReportedForOnlineOwners() {
        long now = BugReportOutbox.MAX_AGE_MS + 100;
        List<Entry> list = List.of(entry("a", A, 0, 0, 0, true), entry("b", B, 0, 0, 0, null),
                entry("fresh", A, now, 0, 0, null));
        assertEquals(List.of("a"),
                BugReportOutbox.expiredOnline(list, Set.of(A)::contains, now).stream().map(Entry::id).toList());
    }

    @Test
    void jsonRoundTripKeepsEveryField() {
        List<Entry> list = List.of(entry("1", A, 7, 2, 9, null), entry("2", B, 8, 0, 3, true),
                new Entry("3", A, "Steve", "Lag", "CPU: x\nGPU: y", "logs/v/S/d", 1, 1, 2, false));
        assertEquals(list, BugReportOutbox.fromJson(BugReportOutbox.toJson(list)));
    }

    @Test
    void corruptJsonYieldsEmptyAndBadEntriesAreSkipped() {
        assertTrue(BugReportOutbox.fromJson("not json").isEmpty());
        assertTrue(BugReportOutbox.fromJson("{}").isEmpty());
        String json = BugReportOutbox.toJson(List.of(entry("1", A, 0, 0, 0, null)))
                .replace("{\"pending\":[", "{\"pending\":[{\"id\":\"x\"},");
        List<Entry> out = new ArrayList<>(BugReportOutbox.fromJson(json));
        assertEquals(1, out.size());
        assertEquals("1", out.get(0).id());
    }

    @Test
    void archivePathMustStayUnderLogs() {
        Path game = Path.of("/game").toAbsolutePath();
        assertNotNull(BugReportOutbox.resolveArchive(game, "logs/0.1.0/Steve-1234/2026-12-06_10.00.00"));
        assertNull(BugReportOutbox.resolveArchive(game, "logs/../saves/world"));
        assertNull(BugReportOutbox.resolveArchive(game, "../etc"));
        assertNull(BugReportOutbox.resolveArchive(game, "logs"));
    }

    @Test
    void withoutInternetNothingIsPickedSoNoLogsAreRead() {
        List<Entry> list = List.of(entry("1", A, 0, 0, 0, null));
        assertTrue(BugReportOutbox.pickForSend(list, Set.of(), u -> true, 1_000, false).isEmpty(),
                "consent withdrawn: no entry is chosen, so its log folder is never read");
        assertEquals("1", BugReportOutbox.pickForSend(list, Set.of(), u -> true, 1_000, true).orElseThrow().id());
    }

    @Test
    void oneUploadAtATime() {
        List<Entry> list = List.of(entry("1", A, 0, 0, 0, null), entry("2", B, 0, 0, 0, null));
        assertTrue(BugReportOutbox.pickForSend(list, Set.of("1"), u -> true, 1_000, true).isEmpty());
    }

    @Test
    void stopReleasesOnlyHandedOffIds() {
        // "a" is on HTTP (first try or retry): it must stay in flight, or a reopened world posts it again.
        // "b" was handed to the server, which stopped before running it: release it.
        try {
            BugReportOutbox.setInFlightForTests(Set.of("a", "b"), Set.of("b"));
            BugReportOutbox.onServerStopped(null);
            assertEquals(Set.of("a"), BugReportOutbox.inFlightForTests());
            BugReportOutbox.onServerStopped(null); // nothing handed any more: "a" stays until its upload ends
            assertEquals(Set.of("a"), BugReportOutbox.inFlightForTests());
        } finally {
            BugReportOutbox.setInFlightForTests(Set.of(), Set.of());
        }
    }

    @Test
    void aReportWrittenAsTheServerClosesWaitsForTheNextOne() {
        try {
            BugReportOutbox.setInFlightForTests(Set.of("a", "b"), Set.of());
            assertFalse(BugReportOutbox.handOver(true, "a"));
            assertEquals(Set.of("b"), BugReportOutbox.inFlightForTests()); // free to be sent again
            assertTrue(BugReportOutbox.handOver(false, "b"));
            BugReportOutbox.started("b");
            BugReportOutbox.onServerStopped(null);
            assertEquals(Set.of("b"), BugReportOutbox.inFlightForTests()); // uploading: not sent twice
        } finally {
            BugReportOutbox.setInFlightForTests(Set.of(), Set.of());
        }
    }
}

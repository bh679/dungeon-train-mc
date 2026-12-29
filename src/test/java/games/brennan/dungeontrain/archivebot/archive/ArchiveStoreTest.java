package games.brennan.dungeontrain.archivebot.archive;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArchiveStoreTest {

    @TempDir
    Path dir;

    @AfterEach
    void reset() {
        ArchiveStore.resetForTests();
    }

    @Test
    void savesAndReadsBackAcrossACacheClear() {
        ArchiveStore.useDirectoryForTests(dir);
        UUID id = UUID.randomUUID();
        ArchiveRecord r = ArchiveRecord.EMPTY.withUnlock(ArchiveProgram.LIFE_STATS)
            .withSort("shared:12", ArchivePurpose.DT_LORE);
        ArchiveStore.save(id, r);
        ArchiveStore.useDirectoryForTests(dir);
        ArchiveRecord back = ArchiveStore.read(id);
        assertEquals(Set.of("life_stats"), back.unlocks());
        assertEquals(Map.of("shared:12", "dt_lore"), back.sorts());
    }

    @Test
    void saveNeverForgets() {
        ArchiveStore.useDirectoryForTests(dir);
        UUID id = UUID.randomUUID();
        ArchiveStore.save(id, ArchiveRecord.EMPTY.withUnlock(ArchiveProgram.LIFE_STATS));
        ArchiveRecord after = ArchiveStore.save(id, ArchiveRecord.EMPTY.withUnlock(ArchiveProgram.MY_STATS));
        assertEquals(Set.of("life_stats", "my_stats"), after.unlocks());
    }

    @Test
    void resetUninstallsProgramsForGoodAndTheyCanBeEarnedAgain() {
        ArchiveStore.useDirectoryForTests(dir);
        UUID id = UUID.randomUUID();
        ArchiveRecord old = ArchiveStore.save(id, ArchiveRecord.EMPTY
            .withUnlock(ArchiveProgram.LIFE_STATS).withUnlock(ArchiveProgram.MY_STATS));
        ArchiveStore.save(id, old.withProgramsCleared());
        ArchiveStore.useDirectoryForTests(dir);
        assertEquals(Set.of(), ArchiveStore.read(id).unlocks());

        // An older copy, as the relay or another save would hold, cannot bring them back.
        assertEquals(Set.of(), ArchiveStore.save(id, old).unlocks());
        assertEquals(Set.of(), ArchiveStore.read(id).union(old).unlocks());

        ArchiveRecord again = ArchiveStore.save(id, ArchiveStore.read(id).withUnlock(ArchiveProgram.LIFE_STATS));
        assertEquals(Set.of("life_stats"), again.unlocks());
        assertEquals(Set.of("life_stats"), old.union(again).unlocks());
        assertEquals(Set.of(), ArchiveStore.save(id, again.withProgramsCleared()).unlocks());
    }

    @Test
    void resetKeepsEverythingButThePrograms() {
        ArchiveStore.useDirectoryForTests(dir);
        UUID id = UUID.randomUUID();
        ArchiveResetPrice booked = new ArchiveResetPrice(1, 3, java.util.List.of(), true, 40);
        ArchiveRecord before = ArchiveStore.save(id, new ArchiveRecord(Set.of("life_stats"),
            Map.of("shared:1", "other"), Map.of("shared:1", "for fun"), ArchivePrintRequest.NONE, 4, 1, booked, 0));
        ArchiveStore.save(id, before.withProgramsCleared());
        ArchiveStore.useDirectoryForTests(dir);
        ArchiveRecord after = ArchiveStore.read(id);
        assertEquals(new ArchiveRecord(Set.of(), before.sorts(), before.notes(), before.request(), 4, 1, booked, 1), after);
        assertEquals(3, after.printPoints());
    }

    @Test
    void aResetFromBeforeTheyWereCountedIsCaughtUpOnce() {
        ArchiveRecord old = ArchiveRecord.EMPTY.withUnlock(ArchiveProgram.LIFE_STATS);
        assertTrue(old.missedReset(true));
        assertFalse(old.missedReset(false), "never reset: the programs stay");
        ArchiveRecord caughtUp = old.withProgramsCleared();
        assertFalse(caughtUp.missedReset(true));
        assertFalse(caughtUp.withUnlock(ArchiveProgram.LIFE_STATS).missedReset(true), "earned again: they stay");
        // Nothing installed at the time still counts it, or the next program earned would go at a later login.
        assertTrue(ArchiveRecord.EMPTY.missedReset(true));
        assertFalse(ArchiveRecord.EMPTY.withProgramsCleared().missedReset(true));
    }

    @Test
    void aFileFromBeforeResetsWereCountedLoads() {
        ArchiveRecord r = ArchiveStore.decode(com.google.gson.JsonParser.parseString("{\"unlocks\":[\"life_stats\"]}"));
        assertEquals(Set.of("life_stats"), r.unlocks());
        assertEquals(0, r.wipes());
    }

    @Test
    void unionKeepsLocalPurposeAndAddsRelayKeys() {
        ArchiveRecord local = ArchiveRecord.EMPTY.withSort("shared:1", ArchivePurpose.STORYTELLING);
        ArchiveRecord relay = new ArchiveRecord(Set.of("leaderboards"), Map.of("shared:1", "", "shared:2", ""));
        ArchiveRecord u = local.union(relay);
        assertEquals("storytelling", u.sorts().get("shared:1"));
        assertEquals(2, u.sortedCount());
        assertTrue(u.programs().contains(ArchiveProgram.LEADERBOARDS));
    }

    @Test
    void relayBodyParsesAndDropsUnknownsAndBadKeys() {
        ArchiveRecord r = ArchiveRelayClient.parse(
            "{\"unlocks\":[\"life_stats\",\"zzz\"],\"sorted\":[\"shared:3\",\"BAD KEY\"]}");
        assertNotNull(r);
        assertEquals(Set.of("life_stats"), r.unlocks());
        assertEquals(Set.of("shared:3"), r.sorts().keySet());
        assertNull(ArchiveRelayClient.parse("[]"));
    }

    @Test
    void bookKeysAreValidAndStable() {
        assertTrue(ArchiveBookKey.isValid(ArchiveBookKey.random("Some Book!", 2)));
        assertTrue(ArchiveBookKey.isValid(ArchiveBookKey.titled("Steve", "Hello world")));
        assertEquals(ArchiveBookKey.titled("Steve", "Hi"), ArchiveBookKey.titled(" Steve", "Hi "));
    }
}

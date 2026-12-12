package games.brennan.dungeontrain.archivebot.archive;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

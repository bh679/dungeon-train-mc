package games.brennan.dungeontrain.archivebot.archive;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ArchiveNoteTest {

    @Test
    void cleansTypedWords() {
        assertEquals("a recipe book", ArchiveNote.clean("  a   recipe\tbook  "));
        assertEquals("redstone", ArchiveNote.clean("§cred\u0007stone"));
        assertEquals("", ArchiveNote.clean("   "));
        assertEquals("", ArchiveNote.clean(null));
        assertEquals(ArchiveNote.MAX, ArchiveNote.clean("x".repeat(100)).length());
    }

    @Test
    void otherKeepsItsWordsAndOthersDropThem() {
        ArchiveRecord r = ArchiveRecord.EMPTY.withSort("shared:1", ArchivePurpose.OTHER, " poems ");
        assertEquals("other", r.sorts().get("shared:1"));
        assertEquals("poems", r.notes().get("shared:1"));
        ArchiveRecord resorted = r.withSort("shared:1", ArchivePurpose.STORYTELLING, "ignored");
        assertFalse(resorted.notes().containsKey("shared:1"));
    }

    @Test
    void notesSurviveTheStoreAndFollowTheirPurposeInAUnion() {
        ArchiveRecord local = ArchiveRecord.EMPTY.withSort("shared:1", ArchivePurpose.OTHER, "poems");
        assertEquals(local, ArchiveStore.decode(ArchiveStore.encode(local)));
        ArchiveRecord relay = new ArchiveRecord(Set.of(), Map.of("shared:1", "", "shared:2", ""));
        ArchiveRecord merged = relay.union(local);
        assertEquals("other", merged.sorts().get("shared:1"));
        assertEquals("poems", merged.notes().get("shared:1"));
        assertEquals(2, merged.sortedCount());
    }
}

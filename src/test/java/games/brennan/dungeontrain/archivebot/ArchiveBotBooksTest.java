package games.brennan.dungeontrain.archivebot;

import static org.junit.jupiter.api.Assertions.assertEquals;

import games.brennan.dungeontrain.archivebot.ArchiveBotBooks.Decision;
import games.brennan.dungeontrain.archivebot.ArchiveBotBooks.Held;
import org.junit.jupiter.api.Test;

/** The hand-over rules: only a player's own signed, kept book ever uploads. */
class ArchiveBotBooksTest {

    /** The player's own kept signed book, sharing allowed. */
    private static Held own() {
        return new Held(false, true, true, true, false, false, false, true);
    }

    @Test
    void ownKeptBookUploads() {
        assertEquals(Decision.UPLOAD_AND_KEEP, ArchiveBotBooks.decide(own()));
    }

    @Test
    void ownBookWithoutSharingIsRefused() {
        assertEquals(Decision.REFUSE_CANNOT_SHARE,
            ArchiveBotBooks.decide(new Held(false, true, true, true, false, false, false, false)));
    }

    @Test
    void bookAndQuillIsRefused() {
        assertEquals(Decision.REFUSE_UNSIGNED,
            ArchiveBotBooks.decide(new Held(true, false, false, false, false, false, false, true)));
    }

    @Test
    void someoneElsesBookIsKeptNotUploaded() {
        assertEquals(Decision.KEEP,
            ArchiveBotBooks.decide(new Held(false, true, true, false, false, false, false, true)));
    }

    @Test
    void foundLootBookIsKept() {
        assertEquals(Decision.KEEP,
            ArchiveBotBooks.decide(new Held(false, true, false, false, false, false, false, true)));
    }

    @Test
    void editorPropArchivedAndNoteBooksNeverUpload() {
        assertEquals(Decision.KEEP, ArchiveBotBooks.decide(new Held(false, true, true, true, true, false, false, true)));
        assertEquals(Decision.KEEP, ArchiveBotBooks.decide(new Held(false, true, true, true, false, true, false, true)));
        assertEquals(Decision.KEEP, ArchiveBotBooks.decide(new Held(false, true, true, true, false, false, true, true)));
    }

    @Test
    void notABookOpensTheArchive() {
        assertEquals(Decision.OPEN_ARCHIVE,
            ArchiveBotBooks.decide(new Held(false, false, false, false, false, false, false, true)));
    }
}

package games.brennan.dungeontrain.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BookReplyRecordsTest {

    @Test
    void roundTrips() {
        BookReplyRecords r = new BookReplyRecords();
        r.counts.put(9, 2);
        r.markHeld(5);
        r.markHeld(3);
        BookReplyRecords back = BookReplyRecords.parse(r.toJson());
        assertEquals(2, back.counts.get(9));
        assertEquals(java.util.List.of(5, 3), new java.util.ArrayList<>(back.held));
    }

    @Test
    void atTheCapTheOldestMakesRoom() {
        BookReplyRecords r = new BookReplyRecords();
        for (int i = 1; i <= BookReplyRecords.MAX_HELD; i++) r.markHeld(i);
        assertTrue(r.markHeld(BookReplyRecords.MAX_HELD + 1), "still records past the cap");
        assertEquals(BookReplyRecords.MAX_HELD, r.held.size());
        assertFalse(r.held.contains(1));
        assertTrue(r.held.contains(BookReplyRecords.MAX_HELD + 1));
    }

    @Test
    void aCorruptFileThrowsSoTheBackupIsRead() {
        assertThrows(RuntimeException.class, () -> BookReplyRecords.parse("{\"heldMail\":[1,2"));
        assertThrows(RuntimeException.class, () -> BookReplyRecords.parse("[]"));
    }
}

package games.brennan.dungeontrain.client.localization.edit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The translator-note draft file: its round trip, and that bad input never throws. */
class TranslatorNoteDraftsTest {

    @Test
    @DisplayName("notes survive a write and a read")
    void roundTrip() {
        Map<String, String> notes = Map.of("lang|gui.x", "kept the pun", "book|random_books/a#title", "短");
        assertEquals(notes, TranslatorNoteDrafts.parse(TranslatorNoteDrafts.serialize(notes)));
    }

    @Test
    @DisplayName("a file of the wrong shape reads as no notes")
    void wrongShapeIsEmpty() {
        assertTrue(TranslatorNoteDrafts.parse("[]").isEmpty());
        assertTrue(TranslatorNoteDrafts.parse("{\"notes\": 3}").isEmpty());
        assertEquals(Map.of("lang|a", "ok"),
            TranslatorNoteDrafts.parse("{\"notes\": {\"lang|a\": \"ok\", \"lang|b\": 7, \"lang|c\": \"  \"}}"));
    }

    @Test
    @DisplayName("a note is one line, trimmed and capped")
    void cleanFlattensAndCaps() {
        assertEquals("a b c", TranslatorNoteDrafts.clean(" a\r\n b\nc "));
        assertEquals("", TranslatorNoteDrafts.clean(null));
        assertEquals(TranslatorNoteDrafts.MAX_NOTE_CHARS,
            TranslatorNoteDrafts.clean("x".repeat(TranslatorNoteDrafts.MAX_NOTE_CHARS + 500)).length());
    }
}

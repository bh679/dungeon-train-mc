package games.brennan.dungeontrain.client.localization.edit;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The shipped translator-note file and its value hash, which the Python importer must agree on. */
class TranslatorNoteRegistryTest {

    @Test
    @DisplayName("the value hash matches scripts/localization/translator_notes.py")
    void hashMatchesImporter() {
        // python3 -c "import translator_notes as t; print(t.note_value_hash('列车不等任何人。'))"
        assertEquals("ba2728a520d6e0e4", TranslatorNoteRegistry.valueHash("列车不等任何人。"));
    }

    @Test
    @DisplayName("lang and book notes load under the editor's unit keys; bad entries are skipped")
    void parsesBothBodies() {
        Map<String, TranslatorNoteRegistry.Entry> notes = TranslatorNoteRegistry.parse(JsonParser.parseString("""
            {"lang": {"gui.x": {"note": "kept the pun", "by": "SandRuin", "value_hash": "abc"},
                      "gui.y": {"note": "", "value_hash": "abc"},
                      "gui.z": "not an object"},
             "books": {"random_books/a#title": {"note": "short", "by": "", "value_hash": "def"}}}
            """));
        assertEquals(new TranslatorNoteRegistry.Entry("kept the pun", "SandRuin", "abc"), notes.get("lang|gui.x"));
        assertEquals("short", notes.get("book|random_books/a#title").note());
        assertEquals(2, notes.size());
        assertTrue(TranslatorNoteRegistry.parse(JsonParser.parseString("[]")).isEmpty());
    }
}

package games.brennan.dungeontrain.train.chatplant;

import games.brennan.dungeontrain.moderation.TextCensor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PlantNamesTest {

    @Test
    @DisplayName("colour codes and invisible characters go, long names are cut, none stays none")
    void cleaned() {
        assertEquals("Maya", PlantNames.shown(" \u00A7cMa\u200Bya\u00A7"));
        assertEquals("", PlantNames.shown(""));
        assertEquals("", PlantNames.shown("\u200B "));
        assertEquals(PlantNames.MAX, PlantNames.shown("\uD83D\uDE00".repeat(40)).codePointCount(0, 2 * PlantNames.MAX));
    }

    @Test
    @DisplayName("a banned word and a link are masked")
    void masked() {
        assertTrue(PlantNames.shown("fuck").contains(TextCensor.MASK), PlantNames.shown("fuck"));
        assertFalse(PlantNames.shown("visit evil-site.com now").contains("evil-site.com"));
    }
}

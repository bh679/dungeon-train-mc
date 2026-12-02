package games.brennan.dungeontrain.narrative.reply;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MailCursorTest {

    @Test
    void movesPastAPageTheyAlreadyHave() {
        assertEquals(150, MailCursor.advance(0, 150, List.of()));
    }

    @Test
    void neverPastALetterStillDue() {
        assertEquals(119, MailCursor.advance(0, 150, List.of(120, 140)));
    }

    @Test
    void neverMovesBack() {
        assertEquals(200, MailCursor.advance(200, 150, List.of(120)));
    }
}

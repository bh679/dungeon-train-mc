package games.brennan.dungeontrain.hack;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HackReplyLineTest {

    @Test
    void cleanDropsFormattingCodesAndControlCharacters() {
        assertEquals("cred  text", HackReplyLine.clean("§cred\u0007 text \n"));
        assertEquals("", HackReplyLine.clean(null));
        assertEquals("", HackReplyLine.clean("  \t "));
    }

    @Test
    void cleanCapsTheLength() {
        assertEquals(HackReplyLine.MAX_CHARS, HackReplyLine.clean("x".repeat(500)).length());
    }

    @Test
    void noLineWithoutAMessage() {
        assertTrue(HackReplyLine.of(null).isEmpty());
        assertTrue(HackReplyLine.of(new HackOutcome(1, 2, "keep", "")).isEmpty());
        assertTrue(HackReplyLine.of(new HackOutcome(1, 2, "reply", "", "§ ")).isEmpty());
    }
}

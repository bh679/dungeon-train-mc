package games.brennan.dungeontrain.narrative.reply;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ReplyStartPrefillTest {

    @Test
    void blankBookGetsTheAuthorOnLineOne() {
        assertEquals(List.of("Steve,\n"), ReplyStart.prefill(List.of(), "Steve"));
        assertEquals(List.of("Steve,\n", "p2"), ReplyStart.prefill(List.of("  ", "p2"), "Steve"));
    }

    @Test
    void existingTextMovesDownALine() {
        assertEquals(List.of("Steve,\nnotes"), ReplyStart.prefill(List.of("notes"), "Steve"));
    }

    @Test
    void alreadyAddressedIsLeftAlone() {
        assertEquals(List.of("Steve,\nhi"), ReplyStart.prefill(List.of("Steve,\nhi"), "Steve"));
    }

    @Test
    void fullFirstPageGetsANewPageInFront() {
        String full = "x".repeat(ReplyStart.MAX_PAGE_CHARS);
        assertEquals(List.of("Steve,\n", full), ReplyStart.prefill(List.of(full), "Steve"));
    }

    @Test
    void noAuthorMeansNoPrefill() {
        assertEquals(List.of(""), ReplyStart.prefill(List.of(), " "));
    }
}

package games.brennan.dungeontrain.narrative;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How many books are left, when more are loaded, and that a pickup never waits for ever. */
final class BookSupplyTest {

    @Test
    @DisplayName("the relay's count wins; without it, total less read; unknown never reads as running out")
    void languageUnread() {
        assertEquals(7, BookSupply.languageUnread(7, 28_000, 135));
        assertEquals(0, BookSupply.languageUnread(0, 28_000, 135));
        assertEquals(27_865, BookSupply.languageUnread(-1, 28_000, 135));
        assertEquals(0, BookSupply.languageUnread(-1, 100, 135), "reads in other languages never go negative");
        assertEquals(BookSupply.UNKNOWN, BookSupply.languageUnread(-1, 0, 135));
        assertEquals(BookSupply.UNKNOWN, BookSupply.left(BookSupply.UNKNOWN, 500, false));
    }

    @Test
    @DisplayName("several reading languages add up, and one unknown makes the sum unknown")
    void plus() {
        assertEquals(30, BookSupply.plus(10, 20));
        assertEquals(BookSupply.UNKNOWN, BookSupply.plus(BookSupply.UNKNOWN, 20));
    }

    @Test
    @DisplayName("books handed out or on a shelf are not left")
    void outstanding() {
        assertEquals(27_000, BookSupply.left(28_000, 1_000, true));
        assertEquals(0, BookSupply.left(30, 50, true));
    }

    @Test
    @DisplayName("a refill that brought nothing: a small language is judged by the window, a big one is not")
    void unproductiveRefill() {
        assertEquals(0, BookSupply.left(150, 0, false));
        assertEquals(150, BookSupply.left(150, 0, true));
        assertEquals(28_000, BookSupply.left(28_000, 0, false));
    }

    @Test
    @DisplayName("refill below 60 usable, but not when the window already holds all that is left")
    void refill() {
        assertTrue(BookSupply.wantsRefill(59, 28_000));
        assertFalse(BookSupply.wantsRefill(60, 28_000));
        assertFalse(BookSupply.wantsRefill(12, 12));
        assertFalse(BookSupply.wantsRefill(0, 0));
        assertEquals(2_000, BookSupply.refillGap(true));
        assertEquals(10_000, BookSupply.refillGap(false));
    }

    @Test
    @DisplayName("an empty window is waited on, for ten seconds at most, and only while more books exist")
    void waiting() {
        assertTrue(BookSupply.shouldWait(0, 28_000, 0));
        assertTrue(BookSupply.shouldWait(0, 28_000, 9_999));
        assertFalse(BookSupply.shouldWait(0, 28_000, 10_000));
        assertFalse(BookSupply.shouldWait(1, 28_000, 0));
        assertFalse(BookSupply.shouldWait(0, 0, 0));
    }

    @Test
    @DisplayName("language totals: listed, not listed, nothing known")
    void totalOf() {
        List<BookLanguages.FamilyTotal> totals = List.of(new BookLanguages.FamilyTotal("en", 28_000));
        assertEquals(28_000, BookLanguages.totalOf("en", totals));
        assertEquals(0, BookLanguages.totalOf("uk", totals));
        assertEquals(-1, BookLanguages.totalOf("uk", List.of()));
    }

    @Test
    void outstandingSkipsReadBooksAndOtherLanguages() {
        // 1-3 handed out, 3-4 on shelves, 2 already read, 90-91 in another language.
        assertEquals(3, BookSupply.outstanding(List.of(1, 2, 3, 90), List.of(3, 4, 91),
                java.util.Set.of(90, 91), id -> id == 2));
        assertEquals(0, BookSupply.outstanding(List.of(90), List.of(),
                java.util.Set.of(90), id -> false));
    }
}

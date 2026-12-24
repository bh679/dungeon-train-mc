package games.brennan.dungeontrain.client.loadingnews;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChangelogPlayerTest {

    private static ChangelogPlayer player(boolean loop) {
        return new ChangelogPlayer(new ChangelogTimeline(new long[] {1000, 1000, 1000}, loop), loop);
    }

    @Test
    @DisplayName("An arrow pauses and steps; time no longer moves the page")
    void step_pauses() {
        ChangelogPlayer p = player(false);
        p.next(500);
        assertTrue(p.paused());
        assertEquals(1, p.page(500));
        assertEquals(1, p.page(99_000));
        p.prev(99_000);
        p.prev(99_000);
        assertEquals(0, p.page(99_000)); // back stops at the first page
    }

    @Test
    @DisplayName("Play gives the page on screen its full time, then carries on")
    void resume_fullTime() {
        ChangelogPlayer p = player(false);
        p.next(500);
        p.next(500);               // page 2, paused
        p.prev(500);               // page 1
        p.resume(10_000);
        assertFalse(p.paused());
        assertEquals(1, p.page(10_999));
        assertEquals(2, p.page(11_000));
        assertEquals(12_000, p.endOfPage(11_500));
        assertEquals(-1, p.page(12_000));
        assertEquals(12_000, p.endedAt());
    }

    @Test
    @DisplayName("In On, stepping past the last page ends the changelog")
    void oneShot_stepPastEnd() {
        ChangelogPlayer p = player(false);
        p.next(0);
        p.next(0);
        p.next(0);
        assertEquals(-1, p.page(0));
        assertFalse(p.paused());
        assertEquals(3, p.pagesShown(0));
        assertEquals(0, p.endedAt());
    }

    @Test
    @DisplayName("In Only, the arrows wrap both ways")
    void loop_wraps() {
        ChangelogPlayer p = player(true);
        p.prev(0);
        assertEquals(2, p.page(0));
        p.next(0);
        assertEquals(0, p.page(0));
    }

    @Test
    @DisplayName("The page on screen counts as shown at once; stepping back never un-shows")
    void shown_forwardOnly() {
        ChangelogPlayer p = player(false);
        assertEquals(1, p.pagesShown(0));
        assertEquals(2, p.pagesShown(1000));
        p.next(1000);
        assertEquals(3, p.pagesShown(1000));
        p.prev(1000);
        p.prev(1000);
        assertEquals(3, p.pagesShown(1000));
    }

    @Test
    @DisplayName("In Only, stepping back from the first page to the last doesn't count the pages skipped over")
    void shown_wrapBackDoesNotCount() {
        ChangelogPlayer p = player(true);
        p.prev(0);
        assertEquals(2, p.page(0));
        assertEquals(1, p.pagesShown(0));
        p.resume(0);
        assertEquals(1, p.pagesShown(5000));
    }

    @Test
    @DisplayName("The end of a change is the end of its last page")
    void endOfPages_lastPage() {
        ChangelogPlayer p = player(false);
        assertEquals(1000, p.endOfPages(500, 0));
        assertEquals(3000, p.endOfPages(500, 2));
        assertEquals(3000, p.endOfPages(1500, 2));
        assertEquals(9000, p.endOfPages(9000, 2)); // already ended
    }
}

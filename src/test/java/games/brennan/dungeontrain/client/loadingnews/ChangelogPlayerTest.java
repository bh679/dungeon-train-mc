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
        assertEquals(3, p.pagesDone(0));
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
    @DisplayName("Seen counts pages stepped past; stepping back never un-sees")
    void seen_forwardOnly() {
        ChangelogPlayer p = player(false);
        p.next(0);
        p.next(0);
        assertEquals(2, p.pagesDone(0));
        p.prev(0);
        p.prev(0);
        assertEquals(2, p.pagesDone(0));
        p.resume(0);               // auto from page 0: nothing more done yet
        assertEquals(2, p.pagesDone(500));
        assertEquals(3, p.pagesDone(3000));
    }
}

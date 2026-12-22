package games.brennan.dungeontrain.client.loadingnews;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChangelogTimelineTest {

    @Test
    @DisplayName("A one-shot timeline walks its lines, then hands back with -1")
    void oneShot_endsAfterLastLine() {
        ChangelogTimeline t = new ChangelogTimeline(new long[] {1000, 2000, 3000}, false);
        assertEquals(0, t.indexAt(0));
        assertEquals(0, t.indexAt(999));
        assertEquals(1, t.indexAt(1000));
        assertEquals(2, t.indexAt(5999));
        assertEquals(-1, t.indexAt(6000));
        assertEquals(6000, t.totalMs());
    }

    @Test
    @DisplayName("A looping timeline starts over after its last line")
    void loop_startsOver() {
        ChangelogTimeline t = new ChangelogTimeline(new long[] {1000, 2000}, true);
        assertEquals(0, t.indexAt(3000));
        assertEquals(1, t.indexAt(4500));
        assertEquals(6000, t.endOfLineAt(4500));
    }

    @Test
    @DisplayName("A line counts as seen only once its whole time has passed")
    void completed_countsWholeLinesOnly() {
        ChangelogTimeline t = new ChangelogTimeline(new long[] {1000, 2000, 3000}, false);
        assertEquals(0, t.completedAt(999));
        assertEquals(1, t.completedAt(1000));
        assertEquals(2, t.completedAt(5999));
        assertEquals(3, t.completedAt(99_000));
    }

    @Test
    @DisplayName("The hold ends with the line on screen, not with the whole changelog")
    void hold_endsWithCurrentLine() {
        ChangelogTimeline t = new ChangelogTimeline(new long[] {1000, 2000, 3000}, false);
        assertEquals(3000, t.endOfLineAt(1500));
        assertEquals(7000, t.endOfLineAt(7000)); // finished: nothing to wait for
    }

    @Test
    @DisplayName("Empty timeline shows nothing")
    void empty() {
        ChangelogTimeline t = new ChangelogTimeline(new long[0], true);
        assertEquals(-1, t.indexAt(0));
        assertEquals(0, t.totalMs());
    }

    @Test
    @DisplayName("Longer lines stay up longer, within the floor and ceiling")
    void lineMs_bounds() {
        assertEquals(ChangelogTimeline.MIN_LINE_MS, ChangelogTimeline.lineMs(""));
        assertEquals(ChangelogTimeline.MAX_LINE_MS, ChangelogTimeline.lineMs("x".repeat(1000)));
        assertTrue(ChangelogTimeline.lineMs("x".repeat(100)) > ChangelogTimeline.lineMs("x".repeat(40)));
    }
}

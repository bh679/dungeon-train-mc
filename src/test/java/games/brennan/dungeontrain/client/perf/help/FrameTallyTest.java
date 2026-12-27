package games.brennan.dungeontrain.client.perf.help;

import games.brennan.dungeontrain.perfhelp.PerfMeasure;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class FrameTallyTest {

    private static final long MS = 1_000_000L;

    static FrameTally play(double seconds, long frameMs) {
        FrameTally t = new FrameTally();
        for (double s = 0; s < seconds; s += frameMs / 1000.0) t.frame(frameMs * MS);
        return t;
    }

    @Test
    void saysHowItRan() {
        FrameTally t = play(57, 20);
        for (int i = 0; i < 30; i++) t.frame(100 * MS); // 3 s of them, just over 1% of the frames
        t.tick(10);
        t.tick(30);
        PerfMeasure m = t.measure(30, 144);
        assertEquals(49, m.fps(), 1.0);
        assertEquals(100, m.worstMs(), 1.0);
        assertEquals(30, m.stutters(), 0.5);
        assertEquals(20, m.tickMs(), 0.01);
        assertEquals(60, m.seconds());
        assertEquals(144, m.cap());
    }

    @Test
    void tooLittlePlayIsNoAnswer() {
        assertNull(play(20, 20).measure(30, 0));
        assertNull(new FrameTally().measure(0, 0));
    }

    @Test
    void guestsHaveNoTick() {
        assertEquals(PerfMeasure.NONE, play(60, 20).measure(30, 0).tickMs());
    }

    @Test
    void addsUpAndSurvivesSaving() {
        FrameTally t = play(40, 20);
        t.frame(9_000 * MS); // past the last bucket
        t.tick(12);
        t.add(play(40, 10));
        assertEquals(t.measure(1, 60), FrameTally.fromJson(t.toJson()).measure(1, 60));
        assertEquals(89, t.seconds(), 0.1);
    }

    @Test
    void historyIsOnlyTheLastTwoMinutes() {
        FrameHistory h = new FrameHistory();
        long now = 1_000_000_000L;
        for (int i = 0; i < 6000; i++) h.frame(50 * MS, now); // five slow minutes
        for (int i = 0; i < 15_000; i++) h.frame(10 * MS, now); // then two and a half fast ones
        assertEquals(100, h.measure(0, now).fps(), 11.0);
        assertEquals(0, h.measure(0, now).stutters());
        assertNull(h.measure(0, now + FrameHistory.STALE_MS + 1));
    }

    @Test
    void historyNeedsHalfAMinute() {
        FrameHistory h = new FrameHistory();
        for (int i = 0; i < 100; i++) h.frame(50 * MS, 1000);
        assertNull(h.measure(0, 1000));
    }
}

package games.brennan.dungeontrain.client.live;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LiveEyeAwayTimeTest {

    private static final double MINUTE = 60_000.0;

    @Test
    @DisplayName("a new Live Eye has 20 seconds, spent in real time on the pause menu")
    void startsAtTwentySeconds() {
        LiveEyeAwayTime fresh = LiveEyeAwayTime.fresh("a");
        assertEquals(20_000.0, fresh.leftMs());
        assertFalse(fresh.after(19_999, true).isSpent());
        assertTrue(fresh.after(20_000, true).isSpent());
        assertEquals(0.0, fresh.after(MINUTE, true).leftMs(), "never below zero");
    }

    @Test
    @DisplayName("playing refills empty to 2 minutes over 20 minutes, and no further")
    void refills() {
        LiveEyeAwayTime empty = LiveEyeAwayTime.fresh("a").spent();
        assertEquals(6_000.0, empty.after(MINUTE, false).leftMs(), 0.001);
        assertEquals(120_000.0, empty.after(20 * MINUTE, false).leftMs(), 0.001);
        assertEquals(120_000.0, empty.after(60 * MINUTE, false).leftMs(), 0.001);
    }

    @Test
    @DisplayName("small ticks add up to the same refill")
    void refillsByTicks() {
        LiveEyeAwayTime t = LiveEyeAwayTime.fresh("a").spent();
        for (int i = 0; i < 1_200; i++) t = t.after(50, false);
        assertEquals(6_000.0, t.leftMs(), 0.01);
    }

    @Test
    @DisplayName("the same eye keeps its time, another starts over")
    void perEye() {
        LiveEyeAwayTime spent = LiveEyeAwayTime.fresh("a").spent();
        assertTrue(spent.forEye("a").isSpent());
        assertEquals(20_000.0, spent.forEye("b").leftMs());
    }

    @Test
    @DisplayName("the clock rounds up and the bar is measured against 2 minutes")
    void shown() {
        assertEquals("2:00", LiveEyeAwayTime.clock(120_000));
        assertEquals("1:42", LiveEyeAwayTime.clock(101_200));
        assertEquals("0:01", LiveEyeAwayTime.clock(1));
        assertEquals("0:00", LiveEyeAwayTime.clock(0));
        assertEquals(0.5, LiveEyeAwayTime.fraction(60_000));
    }

    @Test
    @DisplayName("the bar never touches Back to Game, nor the text the title, at any window height")
    void neverOverlaps() {
        for (int buttonTop = 0; buttonTop <= 400; buttonTop++) {
            LiveEyePauseBar.Place p = LiveEyePauseBar.place(buttonTop, 9);
            assertTrue(p.barTop() + LiveEyePauseBar.BAR_HEIGHT + LiveEyePauseBar.BAR_TO_BUTTON <= buttonTop, "bar, " + buttonTop);
            assertTrue(p.textTop() + 9 < p.barTop(), "text, " + buttonTop);
            assertTrue(p.titleTop() + 9 < p.textTop(), "title, " + buttonTop);
        }
    }

    @Test
    @DisplayName("the title moves up only when the window is short, and stays on screen at the smallest size")
    void titleMovesOnlyWhenTight() {
        assertEquals(new LiveEyePauseBar.Place(32, 43, 53), LiveEyePauseBar.place(62, 9));
        assertEquals(new LiveEyePauseBar.Place(LiveEyePauseBar.TITLE_TOP, LiveEyePauseBar.ROOMY_TEXT_TOP, 67),
            LiveEyePauseBar.place(122, 9));
    }

    @Test
    @DisplayName("the bar narrows on the narrowest screen, clear of the live picture")
    void barNarrows() {
        assertEquals(120, LiveEyePauseBar.barWidth(320));
        assertEquals(160, LiveEyePauseBar.barWidth(427));
    }
}

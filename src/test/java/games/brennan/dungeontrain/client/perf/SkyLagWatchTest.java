package games.brennan.dungeontrain.client.perf;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** When the perk sky is found to slow the game ({@link SkyLagWatch}), and which clicks answer the offer. */
final class SkyLagWatchTest {

    private static final long MS = 1_000_000L;

    /** Plays {@code seconds} of frames of {@code ms}; true if any of them sets it off. */
    private static boolean play(SkyLagWatch watch, double seconds, long ms, boolean open) {
        boolean lagged = false;
        for (long t = 0; t < seconds * 1000; t += ms) lagged |= watch.frame(ms * MS, open);
        return lagged;
    }

    @Test
    @DisplayName("Slow only with the sky open: found once, after three seconds, and again on the next opening")
    void skySlowsTheGame() {
        SkyLagWatch watch = new SkyLagWatch();
        assertFalse(play(watch, 6, 16, false));
        assertFalse(play(watch, 2.8, 40, true), "too early to say");
        assertTrue(play(watch, 0.4, 40, true));
        assertFalse(play(watch, 10, 40, true), "once an opening");
        play(watch, 6, 16, false);
        assertTrue(play(watch, 4, 40, true));
    }

    @Test
    @DisplayName("Already slow before the sky opened, or fast with it open: not the sky's doing")
    void notTheSky() {
        SkyLagWatch slow = new SkyLagWatch();
        play(slow, 6, 40, false);
        assertFalse(play(slow, 5, 44, true), "a little slower than an already slow game");
        SkyLagWatch fast = new SkyLagWatch();
        play(fast, 6, 5, false);
        assertFalse(play(fast, 5, 12, true), "slower, but still smooth");
    }

    @Test
    @DisplayName("A frame cap of 30 is not lag, and neither is one long stutter as the sky opens")
    void capAndStutter() {
        SkyLagWatch capped = new SkyLagWatch();
        play(capped, 6, 34, false);
        assertFalse(play(capped, 5, 34, true));
        SkyLagWatch stutter = new SkyLagWatch();
        play(stutter, 6, 16, false);
        stutter.frame(900 * MS, true);
        assertFalse(play(stutter, 5, 17, true));
    }

    @Test
    @DisplayName("Closed within three seconds: not judged, and the short look does not carry over")
    void closedEarly() {
        SkyLagWatch watch = new SkyLagWatch();
        play(watch, 6, 16, false);
        assertFalse(play(watch, 2, 40, true));
        play(watch, 1, 16, false);
        assertFalse(play(watch, 2, 40, true));
    }

    @Test
    @DisplayName("Nothing to compare with (just joined, or left the world): not judged")
    void nothingBefore() {
        SkyLagWatch watch = new SkyLagWatch();
        assertFalse(play(watch, 5, 40, true));
        play(watch, 6, 16, false);
        watch.reset();
        assertFalse(play(watch, 5, 40, true));
    }

    @Test
    @DisplayName("Only the last five seconds before the sky count, at any frame rate")
    void onlyTheLatestBefore() {
        SkyLagWatch watch = new SkyLagWatch();
        play(watch, 60, 100, false);
        play(watch, 6, 16, false);
        assertTrue(play(watch, 4, 40, true), "the slow minute before that is forgotten");
        SkyLagWatch quick = new SkyLagWatch();
        play(quick, 12, 1, false); // more frames than it holds
        assertTrue(play(quick, 4, 40, true));
    }

    @Test
    @DisplayName("Only the line's own two buttons, with a token, are answers")
    void answers() {
        assertTrue(SkyLagPrompt.isAnswer(List.of("on", "abc")));
        assertTrue(SkyLagPrompt.isAnswer(List.of("no", "abc")));
        assertFalse(SkyLagPrompt.isAnswer(List.of("on")));
        assertFalse(SkyLagPrompt.isAnswer(List.of("on", "")));
        assertFalse(SkyLagPrompt.isAnswer(List.of("off", "abc")));
        assertFalse(SkyLagPrompt.isAnswer(List.of("on", "abc", "x")));
    }
}

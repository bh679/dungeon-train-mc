package games.brennan.dungeontrain.client.live;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LiveRecOverlayTest {

    @Test
    void eyeIsAsTallAsADigitAndRectangular() {
        assertEquals(7, LiveRecOverlay.EYE.length, "a Minecraft digit is 7 pixels tall");
        for (String row : LiveRecOverlay.EYE) assertEquals(LiveRecOverlay.EYE[0].length(), row.length());
    }

    @Test
    void levelBarsFollowTheVoiceAndStayOnTheLine() {
        assertEquals(1, LiveRecOverlay.barHeight(0f), "flat in silence");
        assertEquals(7, LiveRecOverlay.barHeight(1f), "as tall as a digit at the loudest");
        assertEquals(7, LiveRecOverlay.barHeight(3f), "clamped");
        for (float l = 0; l < 1; l += 0.05f) assertTrue(LiveRecOverlay.barHeight(l) <= LiveRecOverlay.barHeight(l + 0.05f));
        assertTrue(LiveRecOverlay.barHeight(0.2f) < LiveRecOverlay.barHeight(0.55f), "quiet below normal");
        assertTrue(LiveRecOverlay.barHeight(0.55f) < LiveRecOverlay.barHeight(0.9f), "normal below loud");
    }

    @Test
    void eyeSpansCoverExactlyTheHashes() {
        int set = 0;
        for (String row : LiveRecOverlay.EYE) set += (int) row.chars().filter(c -> c == '#').count();
        int covered = 0;
        for (int[] run : LiveRecOverlay.EYE_SPANS) {
            for (int x = run[0]; x < run[1]; x++) assertEquals('#', LiveRecOverlay.EYE[run[2]].charAt(x));
            covered += run[1] - run[0];
        }
        assertEquals(set, covered);
    }

    @Test
    void theMicHintShowsForTheFirstSecondsOfAStreamAndAgainAfterTheInventoryCloses() {
        LiveRecOverlay.MicHint.reset();
        long start = 1_000_000;
        assertTrue(LiveRecOverlay.MicHint.showing(start, start), "from the first frame");
        assertTrue(LiveRecOverlay.MicHint.showing(start + LiveRecOverlay.MicHint.FIRST_MS - 1, start));
        assertFalse(LiveRecOverlay.MicHint.showing(start + LiveRecOverlay.MicHint.FIRST_MS, start), "gone after its window");
        long closed = start + 60_000;
        LiveRecOverlay.MicHint.screenClosed(closed);
        assertTrue(LiveRecOverlay.MicHint.showing(closed, start), "back when the inventory closes with the mic off");
        assertTrue(LiveRecOverlay.MicHint.showing(closed + LiveRecOverlay.MicHint.AFTER_CLOSE_MS - 1, start));
        assertFalse(LiveRecOverlay.MicHint.showing(closed + LiveRecOverlay.MicHint.AFTER_CLOSE_MS, start));
        LiveRecOverlay.MicHint.reset();
        assertFalse(LiveRecOverlay.MicHint.showing(closed, start));
    }
}

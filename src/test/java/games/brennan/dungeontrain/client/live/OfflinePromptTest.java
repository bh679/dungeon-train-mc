package games.brennan.dungeontrain.client.live;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The prompt over offline footage: when it shows, how it fades, and that its text fits. */
final class OfflinePromptTest {

    private static LiveFeedSource.Frame frame(LiveFeedSource.Kind kind, boolean replay) {
        return new LiveFeedSource.Frame(kind, "u", replay, -1, false);
    }

    @Test
    @DisplayName("only a replay's picture gets the prompt")
    void showsOverReplayPictureOnly() {
        for (LiveFeedSource.Kind kind : LiveFeedSource.Kind.values()) {
            assertFalse(OfflinePrompt.showsOver(frame(kind, false)), kind + " live");
            assertEquals(kind == LiveFeedSource.Kind.PICTURE, OfflinePrompt.showsOver(frame(kind, true)), kind + " replay");
        }
    }

    @Test
    @DisplayName("fades between half and fully solid, once every two seconds")
    void fades() {
        float min = 1f, max = 0f;
        for (long t = 0; t < OfflinePrompt.PULSE_MS; t++) {
            float a = OfflinePrompt.alphaAt(t);
            min = Math.min(min, a);
            max = Math.max(max, a);
            assertEquals(a, OfflinePrompt.alphaAt(t + 5 * OfflinePrompt.PULSE_MS), 1e-6f);
        }
        assertEquals(0.5f, min, 1e-4f);
        assertEquals(1f, max, 1e-4f);
    }

    @Test
    @DisplayName("text is full size where it fits and shrinks to the screen's width where it does not")
    void textFits() {
        assertEquals(1f, OfflinePrompt.textScale(76, 0.75f, 0.75f));
        float[][] screens = {{0.75f, 0.75f}, {2.75f, 0.75f}, {0.75f, 2.75f}, {160f, 90f}};
        for (float[] s : screens) {
            float canvasWidth = OfflinePrompt.CANVAS * s[0] / Math.min(s[0], s[1]);
            for (int widest : new int[] {1, 76, 130, 900}) {
                float scale = OfflinePrompt.textScale(widest, s[0], s[1]);
                assertTrue(scale > 0 && scale <= 1f);
                assertTrue(widest * scale < canvasWidth, widest + " on " + s[0] + "x" + s[1]);
            }
        }
        assertEquals(1f, OfflinePrompt.textScale(130, 160f, 90f), "a wide screen has room a square one lacks");
    }

    @Test
    @DisplayName("a note is taken once, so it never reaches the next TV")
    void notedOnce() {
        OfflinePrompt.note(true);
        assertTrue(OfflinePrompt.take());
        assertFalse(OfflinePrompt.take());
    }
}

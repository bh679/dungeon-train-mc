package games.brennan.dungeontrain.client.live.audio;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The bars by the mic follow how loud the voice is, not just whether there is one. */
class VoiceBarsTest {

    private static final int RATE = 48_000;
    private static final int WINDOW = (int) (RATE * VoiceBars.WINDOW_S);

    /** A block whose RMS is {@code db} below full scale. */
    private static short[] at(double db, int n) {
        short[] s = new short[n];
        Arrays.fill(s, (short) Math.round(Short.MAX_VALUE * Math.pow(10, db / 20)));
        return s;
    }

    private static float newest(double db) {
        VoiceBars b = new VoiceBars(RATE);
        b.update(at(db, WINDOW), WINDOW);
        return b.levels()[VoiceBars.COUNT - 1];
    }

    @Test
    void louderSpeechMakesTallerBars() {
        float quiet = newest(-34), normal = newest(-25), loud = newest(-15);
        assertTrue(quiet > 0.1f && quiet < 0.35f, "quiet: " + quiet);
        assertTrue(normal > 0.4f && normal < 0.7f, "normal leaves room above: " + normal);
        assertTrue(loud > 0.8f, "loud: " + loud);
        assertEquals(0f, newest(-60), "a quiet room is flat");
    }

    @Test
    void eachSliceMovesTheBarsAlongByOne() {
        VoiceBars b = new VoiceBars(RATE);
        b.update(at(-12, WINDOW), WINDOW);
        b.update(new short[WINDOW], WINDOW);
        float[] l = b.levels();
        assertTrue(l[3] > 0.95f, "the loud slice moved one along: " + Arrays.toString(l));
        assertEquals(0f, l[4]);
    }

    @Test
    void theBlockSizeDoesNotMatter() {
        VoiceBars big = new VoiceBars(RATE), small = new VoiceBars(RATE);
        short[] s = at(-20, WINDOW * 3);
        big.update(s, s.length);
        for (int i = 0; i < s.length; i += 480) small.update(Arrays.copyOfRange(s, i, i + 480), 480);
        assertArrayEquals(big.levels(), small.levels(), 1e-6f);
    }

    @Test
    void aResetIsFlatAtOnce() {
        VoiceBars b = new VoiceBars(RATE);
        b.update(at(-12, WINDOW * 5), WINDOW * 5);
        b.reset();
        assertArrayEquals(new float[VoiceBars.COUNT], b.levels());
    }
}

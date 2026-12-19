package games.brennan.dungeontrain.client.live.audio;

/**
 * The five small bars by the mic icon: the voice's loudness over the last moments, oldest first, each bar
 * one {@link #WINDOW_S} slice. Measured on the voice as spoken, before the automatic gain evens it out, so
 * quiet speech stays low and loud speech stands tall. Fed and reset on the pump thread; {@link #levels()}
 * may be read from any. Slices are counted in samples at {@code rate}, so any block size works.
 */
final class VoiceBars {

    static final int COUNT = 5;
    static final double WINDOW_S = 0.06;
    /** Quieter than this is a flat bar: just under where the noise gate opens. */
    static final double FLOOR_DB = -40;
    /** Louder than this is a full bar: raised voice close to the mic. */
    static final double CEIL_DB = -12;
    private static final float[] FLAT = new float[COUNT];

    private final int window;
    private double sum;
    private int counted;
    /** Replaced, never written into, so a reader always sees one whole set. */
    private volatile float[] levels = FLAT;

    VoiceBars(int rate) {
        window = (int) Math.round(rate * WINDOW_S);
    }

    void update(short[] s, int n) {
        for (int i = 0; i < n; i++) {
            sum += (double) s[i] * s[i];
            if (++counted < window) continue;
            push((float) normalised(Math.sqrt(sum / counted)));
            sum = 0;
            counted = 0;
        }
    }

    void reset() {
        sum = 0;
        counted = 0;
        levels = FLAT;
    }

    /** Each bar's loudness, 0 to 1, oldest first. */
    float[] levels() {
        return levels.clone();
    }

    private void push(float level) {
        float[] next = new float[COUNT];
        System.arraycopy(levels, 1, next, 0, COUNT - 1);
        next[COUNT - 1] = level;
        levels = next;
    }

    /** An RMS in 16-bit sample units on the bars' 0..1 decibel scale. */
    static double normalised(double rms) {
        if (rms <= 0) return 0;
        double db = 20 * Math.log10(rms / Short.MAX_VALUE);
        return Math.max(0, Math.min(1, (db - FLOOR_DB) / (CEIL_DB - FLOOR_DB)));
    }
}

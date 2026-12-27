package games.brennan.dungeontrain.perfhelp;

/**
 * How the game ran over a stretch of real play.
 *
 * @param fps       median frame rate
 * @param worstMs   the frame time only 1% of frames were slower than
 * @param stutters  frames of 50 ms or more, per minute
 * @param tickMs    the server's average tick, or {@link #NONE} for a multiplayer guest
 * @param cap       the frame limit in force, or 0
 * @param seconds   how much play was measured
 */
public record PerfMeasure(float fps, float worstMs, float stutters, float tickMs, int cap, int seconds) {

    public static final float NONE = -1f;

    public PerfMeasure {
        fps = bounded(fps, 0, 10_000);
        worstMs = bounded(worstMs, 0, 60_000);
        stutters = bounded(stutters, 0, 10_000);
        tickMs = tickMs >= 0 ? bounded(tickMs, 0, 60_000) : NONE;
        cap = Math.max(0, Math.min(10_000, cap));
        seconds = Math.max(0, Math.min(86_400, seconds));
    }

    /** Whether the frame limit, not the machine, decided the frame rate. */
    public boolean atCap() {
        return cap > 0 && fps >= cap * 0.95f;
    }

    private static float bounded(float v, float min, float max) {
        return Float.isFinite(v) ? Math.max(min, Math.min(max, v)) : min;
    }
}

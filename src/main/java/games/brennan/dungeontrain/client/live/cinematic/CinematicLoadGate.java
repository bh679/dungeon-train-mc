package games.brennan.dungeontrain.client.live.cinematic;

import games.brennan.dungeontrain.client.snapshot.SnapshotPerformanceGate;
import games.brennan.dungeontrain.config.LiveFeedClientConfig.CinematicShots;

/**
 * Is the game running well enough to draw the world a second time for viewers?
 *
 * <p>An outside shot costs one extra world draw per stream frame. It starts only with frame rate
 * and tick speed to spare, and is cut once either has been low for two seconds, or at once when it
 * falls so far that play suffers: a single hiccup, a chunk loading, is not a slow computer. The bar
 * to start is higher than the bar to stay, so a shot does not flicker on and off at the edge. High accepts a lower frame rate:
 * the player asked for more shots. Neither mode runs through slow ticks, which hurt play in a way
 * no setting can have meant.</p>
 *
 * <p>Pure numbers, as {@link SnapshotPerformanceGate}: the caller reads the frame rate and tick
 * speed and passes them in.</p>
 */
public final class CinematicLoadGate {

    static final int AUTO_START_FPS = 50;
    static final int AUTO_CUT_FPS = 40;
    static final int HIGH_START_FPS = 35;
    static final int HIGH_CUT_FPS = 28;
    static final int START_TPS = 19;
    static final int CUT_TPS = 18;
    /** Below either of these a shot ends at once, in every mode. */
    static final int FLOOR_FPS = 25;
    static final int FLOOR_TPS = 15;
    /** A computer that never dips below these during a shot has room for more. 55 lets a 60 fps cap pass. */
    static final int SMOOTH_FPS = 55;
    static final double SMOOTH_TPS = 19.0;

    /** Ticks in a row the start test must hold before a shot begins (2 s). */
    public static final int START_STREAK_TICKS = 40;
    /** Ticks in a row a running shot may be below its bar before it ends (2 s). */
    static final int SLOW_GRACE_TICKS = 40;

    private CinematicLoadGate() {}

    /** Room to start a shot. Unknown tick speed never blocks; a frame rate of 0 is "not measured yet" and does. */
    public static boolean canStart(CinematicShots mode, int fps, double tps, boolean tpsKnown) {
        if (mode == CinematicShots.OFF || fps <= 0) return false;
        int minFps = mode == CinematicShots.HIGH ? HIGH_START_FPS : AUTO_START_FPS;
        return SnapshotPerformanceGate.ok(fps, minFps, tps, START_TPS, tpsKnown);
    }

    /** A running shot must end now, having been {@link #tooSlow} for {@code slowTicks} ticks in a row. */
    public static boolean mustCut(CinematicShots mode, int slowTicks, int fps, double tps, boolean tpsKnown) {
        return mode == CinematicShots.OFF || slowTicks >= SLOW_GRACE_TICKS
            || !SnapshotPerformanceGate.ok(fps, FLOOR_FPS, tps, FLOOR_TPS, tpsKnown);
    }

    /** The lowest frame rate and tick speed of a whole shot leave room for more shots. */
    static boolean smooth(int lowestFps, double lowestTps) {
        return lowestFps >= SMOOTH_FPS && lowestTps >= SMOOTH_TPS;
    }

    /** Below what a running shot needs. */
    public static boolean tooSlow(CinematicShots mode, int fps, double tps, boolean tpsKnown) {
        if (mode == CinematicShots.OFF) return true;
        int minFps = mode == CinematicShots.HIGH ? HIGH_CUT_FPS : AUTO_CUT_FPS;
        return !SnapshotPerformanceGate.ok(fps, minFps, tps, CUT_TPS, tpsKnown);
    }
}

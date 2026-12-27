package games.brennan.dungeontrain.client.live.cinematic;

import games.brennan.dungeontrain.client.snapshot.SnapshotPerformanceGate;
import games.brennan.dungeontrain.config.LiveFeedClientConfig.CinematicShots;

/**
 * Is the game running well enough to draw the world a second time for viewers?
 *
 * <p>An outside shot costs one extra world draw per stream frame. It starts only with frame rate
 * and tick speed to spare, and is cut as soon as either falls. The bar to start is higher than the
 * bar to stay, so a shot does not flicker on and off at the edge. High accepts a lower frame rate:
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

    /** Ticks in a row the start test must hold before a shot begins (5 s). */
    public static final int START_STREAK_TICKS = 100;

    private CinematicLoadGate() {}

    /** Room to start a shot. Unknown tick speed never blocks; a frame rate of 0 is "not measured yet" and does. */
    public static boolean canStart(CinematicShots mode, int fps, double tps, boolean tpsKnown) {
        if (mode == CinematicShots.OFF || fps <= 0) return false;
        int minFps = mode == CinematicShots.HIGH ? HIGH_START_FPS : AUTO_START_FPS;
        return SnapshotPerformanceGate.ok(fps, minFps, tps, START_TPS, tpsKnown);
    }

    /** A running shot must end now. */
    public static boolean mustCut(CinematicShots mode, int fps, double tps, boolean tpsKnown) {
        if (mode == CinematicShots.OFF) return true;
        int minFps = mode == CinematicShots.HIGH ? HIGH_CUT_FPS : AUTO_CUT_FPS;
        return !SnapshotPerformanceGate.ok(fps, minFps, tps, CUT_TPS, tpsKnown);
    }
}

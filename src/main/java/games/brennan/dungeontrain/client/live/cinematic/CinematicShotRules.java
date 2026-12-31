package games.brennan.dungeontrain.client.live.cinematic;

import games.brennan.dungeontrain.config.LiveFeedClientConfig.CinematicShots;

/**
 * How long an outside shot runs and how long the stream stays on the player's own view between
 * shots. Pure numbers, in game ticks.
 *
 * <p>Carriages the player has already passed get longer shots more often: the mobs there are
 * dealt with, so the computer has less to do and the player is less likely to need every frame for
 * a fight. High shows more of them everywhere, and so does a computer that stayed smooth through its
 * last shot.</p>
 */
public final class CinematicShotRules {

    /** Why a shot ended, which decides how soon the next may start. */
    public enum Cut {
        /** Ran its full length. */
        TIME,
        /** A fight, or a mob close by. */
        COMBAT,
        /** A menu opened. */
        SCREEN,
        /** The player walked somewhere that can't be seen from outside. */
        LEFT_SPOT,
        /** Terrain or a carriage came between the camera and the player. */
        VIEW_BLOCKED,
        /** An early shot ran out of patience: the player never walked into it. */
        NO_SHOW,
        /** Frame rate or tick speed fell. */
        LOAD,
        /** The stream ended, the setting changed, or a photo needed the frames. */
        STOPPED
    }

    private static final int SECOND = 20;

    /** How long a shot runs and how long the wait after it is, in ticks. */
    record Timing(int shot, int gap) {
        static Timing seconds(int shot, int gap) {
            return new Timing(shot * SECOND, gap * SECOND);
        }
    }

    static final Timing NONE = new Timing(0, 0);
    static final Timing AUTO_NEW = Timing.seconds(15, 12);
    static final Timing AUTO_PASSED = Timing.seconds(25, 8);
    static final Timing HIGH_NEW = Timing.seconds(25, 8);
    static final Timing HIGH_PASSED = Timing.seconds(40, 5);
    /** The same four on a computer that stayed smooth through its last shot ({@link CinematicHeadroom}). */
    static final Timing AUTO_NEW_SMOOTH = Timing.seconds(25, 6);
    static final Timing AUTO_PASSED_SMOOTH = Timing.seconds(40, 4);
    static final Timing HIGH_NEW_SMOOTH = Timing.seconds(40, 4);
    static final Timing HIGH_PASSED_SMOOTH = Timing.seconds(60, 3);

    /** After a first cut for load; doubles with each one in a row, up to {@link #LOAD_WAIT_MAX}. */
    static final int LOAD_WAIT = 60 * SECOND;
    static final int LOAD_WAIT_MAX = 600 * SECOND;
    private static final int LOAD_DOUBLINGS_MAX = 4;
    /** Every shot stays up at least this long, unless its ending {@linkplain #endsNow cannot wait}. */
    public static final int MIN_SHOT = 6 * SECOND;
    /** After a fight, the same quiet stretch the fight test itself asks for. */
    static final int COMBAT_WAIT = CombatWatch.QUIET_TICKS;
    /** After a shot the player's own moves cut short: the next one is due as soon as they can be seen again. */
    static final int MOVED_WAIT = 4 * SECOND;

    /** An early shot looks at the spot ahead this long, waiting for the player to walk in. */
    public static final int ARRIVE_WAIT = 7 * SECOND;
    /** After a no-show, no early shot for this long, or pacing in a room would keep showing an empty doorway. */
    public static final int NO_SHOW_PAUSE = 15 * SECOND;

    private CinematicShotRules() {}

    static Timing timing(CinematicShots mode, boolean passedCarriage, boolean smooth) {
        return switch (mode) {
            case OFF -> NONE;
            case AUTO -> passedCarriage
                ? (smooth ? AUTO_PASSED_SMOOTH : AUTO_PASSED)
                : (smooth ? AUTO_NEW_SMOOTH : AUTO_NEW);
            case HIGH -> passedCarriage
                ? (smooth ? HIGH_PASSED_SMOOTH : HIGH_PASSED)
                : (smooth ? HIGH_NEW_SMOOTH : HIGH_NEW);
        };
    }

    /** The longest a shot may run. 0 with the setting off. */
    public static int shotTicks(CinematicShots mode, boolean passedCarriage, CinematicHeadroom headroom) {
        return timing(mode, passedCarriage, headroom.smooth()).shot();
    }

    /**
     * How long the stream stays on the player's own view after a shot that ended for {@code cut}.
     * {@code headroom} already counts that shot.
     */
    public static int waitTicks(CinematicShots mode, boolean passedCarriage, CinematicHeadroom headroom, Cut cut) {
        int base = timing(mode, passedCarriage, headroom.smooth()).gap();
        return switch (cut) {
            case LOAD -> Math.max(base, loadWait(headroom.slowdowns()));
            case COMBAT -> COMBAT_WAIT;
            case LEFT_SPOT, VIEW_BLOCKED, SCREEN, NO_SHOW -> Math.min(base, MOVED_WAIT);
            case TIME, STOPPED -> base;
        };
    }

    /**
     * Whether a shot that has run {@code ranTicks} ends for {@code cut} now, or first runs out its
     * {@link #MIN_SHOT}. A menu, walking out of sight and something in the way can wait; a slowdown, a
     * fight and a stop cannot.
     */
    static boolean endsNow(Cut cut, long ranTicks) {
        return switch (cut) {
            case SCREEN, LEFT_SPOT, VIEW_BLOCKED -> ranTicks >= MIN_SHOT;
            case TIME, COMBAT, NO_SHOW, LOAD, STOPPED -> true;
        };
    }

    /** 1, 2, 4, 8, then 10 minutes, for the first to fifth cuts in a row and any later one. */
    private static int loadWait(int slowdowns) {
        int doublings = Math.clamp(slowdowns - 1, 0, LOAD_DOUBLINGS_MAX);
        return Math.min(LOAD_WAIT << doublings, LOAD_WAIT_MAX);
    }
}

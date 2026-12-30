package games.brennan.dungeontrain.client.live.cinematic;

import games.brennan.dungeontrain.config.LiveFeedClientConfig.CinematicShots;

/**
 * How long an outside shot runs and how long the stream stays on the player's own view between
 * shots. Pure numbers, in game ticks.
 *
 * <p>Carriages the player has already passed get longer shots more often: the mobs there are
 * dealt with, so the computer has less to do and the player is less likely to need every frame for
 * a fight. High shows more of them everywhere.</p>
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
        /** Frame rate or tick speed fell. */
        LOAD,
        /** The stream ended, the setting changed, or a photo needed the frames. */
        STOPPED
    }

    private static final int SECOND = 20;

    static final int AUTO_NEW_SHOT = 15 * SECOND;
    static final int AUTO_NEW_WAIT = 12 * SECOND;
    static final int AUTO_PASSED_SHOT = 25 * SECOND;
    static final int AUTO_PASSED_WAIT = 8 * SECOND;
    static final int HIGH_NEW_SHOT = 25 * SECOND;
    static final int HIGH_NEW_WAIT = 8 * SECOND;
    static final int HIGH_PASSED_SHOT = 40 * SECOND;
    static final int HIGH_PASSED_WAIT = 5 * SECOND;

    /** After a cut for load, the computer gets a minute before another try. */
    static final int LOAD_WAIT = 60 * SECOND;
    /** After a fight, the same quiet stretch the fight test itself asks for. */
    static final int COMBAT_WAIT = CombatWatch.QUIET_TICKS;
    /** After a shot the player's own moves cut short: the next one is due as soon as they can be seen again. */
    static final int MOVED_WAIT = 4 * SECOND;

    private CinematicShotRules() {}

    /** The longest a shot may run. 0 with the setting off. */
    public static int shotTicks(CinematicShots mode, boolean passedCarriage) {
        return switch (mode) {
            case OFF -> 0;
            case AUTO -> passedCarriage ? AUTO_PASSED_SHOT : AUTO_NEW_SHOT;
            case HIGH -> passedCarriage ? HIGH_PASSED_SHOT : HIGH_NEW_SHOT;
        };
    }

    /** How long the stream stays on the player's own view after a shot that ended for {@code cut}. */
    public static int waitTicks(CinematicShots mode, boolean passedCarriage, Cut cut) {
        int base = switch (mode) {
            case OFF -> 0;
            case AUTO -> passedCarriage ? AUTO_PASSED_WAIT : AUTO_NEW_WAIT;
            case HIGH -> passedCarriage ? HIGH_PASSED_WAIT : HIGH_NEW_WAIT;
        };
        return switch (cut) {
            case LOAD -> Math.max(base, LOAD_WAIT);
            case COMBAT -> COMBAT_WAIT;
            case LEFT_SPOT, VIEW_BLOCKED, SCREEN -> Math.min(base, MOVED_WAIT);
            case TIME, STOPPED -> base;
        };
    }
}

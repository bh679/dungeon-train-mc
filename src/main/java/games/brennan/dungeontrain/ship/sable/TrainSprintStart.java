package games.brennan.dungeontrain.ship.sable;

/**
 * Spots the tick a player starts a new sprint, for {@link TrainCrawlEntry}.
 *
 * <p>Goes by the keys rather than the sprint itself: a player already touching a train block never
 * shows as sprinting, because the sprint is cancelled in the same tick it starts. So a press counts,
 * from a standstill against the block or on a quick second try, and keys simply held down through a
 * run into the block do not.</p>
 *
 * <p>Pure and immutable: feed each tick's {@link Keys} to {@link #next} and read {@link #began}.</p>
 *
 * @param forward           forward was held last tick
 * @param keysHeld          sprint and forward were held together last tick
 * @param sprinting         the player was sprinting last tick
 * @param sinceForwardPress ticks since forward was last pressed
 * @param sinceSprint       ticks since the player last sprinted, held the keys to or double-tapped
 * @param began             whether a new sprint began on the tick last fed in
 */
public record TrainSprintStart(boolean forward, boolean keysHeld, boolean sprinting,
                               int sinceForwardPress, int sinceSprint, boolean began) {

    /** Longest gap between two presses of forward that starts a sprint. The game's own figure. */
    public static final int DOUBLE_TAP_TICKS = 6;
    /** A sprint with no key press behind it counts as new only after this many ticks without one. */
    public static final int SPRINT_REST_TICKS = 10;
    /** Longer ago than any limit here. */
    private static final int LONG_AGO = 1_000_000;

    /** Nothing pressed, nothing remembered. */
    public static final TrainSprintStart NONE =
            new TrainSprintStart(false, false, false, LONG_AGO, LONG_AGO, false);

    /**
     * One tick of input.
     *
     * @param forward   forward is held
     * @param sprintKey the sprint key is held, or toggled on
     * @param sprinting the game has the player sprinting
     * @param canSprint the player may start a sprint (fed enough)
     */
    public record Keys(boolean forward, boolean sprintKey, boolean sprinting, boolean canSprint) {}

    /** The state after one more tick. */
    public TrainSprintStart next(Keys keys) {
        int forwardAgo = older(sinceForwardPress);
        int sprintAgo = older(sinceSprint);
        boolean pressed = keys.forward() && !forward;
        boolean held = keys.canSprint() && keys.forward() && keys.sprintKey();

        boolean byKeys = held && !keysHeld;
        boolean byDoubleTap = keys.canSprint() && pressed && forwardAgo <= DOUBLE_TAP_TICKS;
        boolean byItself = keys.sprinting() && sprintAgo > SPRINT_REST_TICKS;
        boolean starts = !sprinting && (byKeys || byDoubleTap || byItself);

        return new TrainSprintStart(keys.forward(), held, keys.sprinting(), pressed ? 0 : forwardAgo,
                keys.sprinting() || held || starts ? 0 : sprintAgo, starts);
    }

    private static int older(int ticks) {
        return Math.min(LONG_AGO, ticks + 1);
    }
}

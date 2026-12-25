package games.brennan.dungeontrain.ship.sable;

/**
 * When a player drops into a crawl to go under a low block of the train, and when they get up.
 *
 * <p>Left to Sable, a player at a one-block hole drops into a crawl only when the train's own
 * motion carries the block into them: riding and moving with the train, or off it and moving
 * against it. This rule adds the other sides, on the train or off it: a player who starts a sprint
 * right beside such a hole is put into a crawl. It starts nothing for a sprint that was already
 * running when it reached the hole, and never stops a crawl Sable allows.</p>
 *
 * <p>Pure: the client gathers the facts each tick ({@code TrainCrawlEntryClient}) and
 * {@link SubLevelPoseFit} refuses the upright poses while the entry is on.</p>
 */
public final class TrainCrawlEntry {

    /** A sprint counts as new only after this many ticks without sprinting. */
    public static final int SPRINT_REST_TICKS = 10;
    /** How long after a sprint began it can still start an entry. */
    public static final int SPRINT_WINDOW_TICKS = 10;
    /** How far from where the sprint began the hole may be. */
    public static final double SPRINT_START_REACH = 1.0;
    /** How far ahead a standing body is tried against the block over the hole. */
    public static final double STANDING_PROBE = 0.15;
    /** How far ahead a crawling body must fit. */
    public static final double CRAWL_PROBE = 0.35;
    /** Shaved off each side when asking whether a body is inside a train block. Sable leaves a rider up to 0.03 in. */
    public static final double INSIDE_MARGIN = 0.04;
    /** Ticks an entry is kept while the player keeps pressing forward, enough to get the body under the block. */
    public static final int ENTRY_HOLD_TICKS = 6;

    private TrainCrawlEntry() {}

    /**
     * What the client saw this tick.
     *
     * @param enabled               the player's Train Crawl option
     * @param able                  on the ground and not flying, riding, swimming, gliding or sleeping
     * @param forward               pressing forward
     * @param blockedSideways       stopped by a block this tick
     * @param ticksSinceSprintBegan ticks since a new sprint (or holding sprint and forward) began, or a negative number if none
     * @param movedSinceSprintBegan how far the player has moved since then, along the train when riding it, else over the ground
     * @param standingBlockedAhead  a standing body {@link #STANDING_PROBE} ahead is inside a train block
     * @param crawlFitsAhead        a crawling body {@link #CRAWL_PROBE} ahead is inside nothing
     * @param standingInside        a standing body here is inside a train block
     */
    public record Facts(boolean enabled, boolean able, boolean forward, boolean blockedSideways,
                        int ticksSinceSprintBegan, double movedSinceSprintBegan,
                        boolean standingBlockedAhead, boolean crawlFitsAhead, boolean standingInside) {}

    /** Whether a player with no entry running starts one. */
    public static boolean starts(Facts facts) {
        return facts.enabled() && facts.able() && facts.forward() && facts.blockedSideways()
                && facts.ticksSinceSprintBegan() >= 0
                && facts.ticksSinceSprintBegan() <= SPRINT_WINDOW_TICKS
                && facts.movedSinceSprintBegan() <= SPRINT_START_REACH
                && facts.standingBlockedAhead() && facts.crawlFitsAhead();
    }

    /** Whether an entry that has run for {@code ticksActive} ticks carries on. */
    public static boolean holds(Facts facts, int ticksActive) {
        if (!facts.enabled()) return false;
        if (facts.standingInside()) return true;
        return ticksActive < ENTRY_HOLD_TICKS && facts.forward();
    }

    /** Whether a sprint seen now is a new one, given the last tick the player was sprinting. */
    public static boolean isNewSprint(long now, long lastSprintTick) {
        return now - lastSprintTick > SPRINT_REST_TICKS;
    }
}

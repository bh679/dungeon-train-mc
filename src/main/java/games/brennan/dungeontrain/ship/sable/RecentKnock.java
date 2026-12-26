package games.brennan.dungeontrain.ship.sable;

/**
 * How long a hit, blast or shove still counts for the crawl under low train blocks.
 *
 * <p>Knockback can leave a player a hair inside a block they were thrown against, and Sable then
 * drops them into a crawl. While a knock is recent, FIXED ({@link TrainCrawlMode#FIXED}) keeps them
 * standing wherever they fit; see {@link SubLevelPoseFit}. Pure.</p>
 */
public final class RecentKnock {

    /** Ticks a knock counts for: long enough to be thrown against a wall and come to rest. */
    public static final int WINDOW_TICKS = 20;
    /** The tick of a knock that never happened. */
    public static final long NEVER = Long.MIN_VALUE / 2;
    /** A push slower than this (blocks a tick, squared) is not a knock. */
    private static final double SMALLEST_PUSH_SQR = 1.0E-4;

    private RecentKnock() {}

    /** Whether a knock at {@code knockTick} still counts at {@code now}. */
    public static boolean counts(long now, long knockTick) {
        return now - knockTick <= WINDOW_TICKS;
    }

    /** Whether a push of this speed is a knock at all. */
    public static boolean isKnock(double x, double y, double z) {
        return x * x + y * y + z * z > SMALLEST_PUSH_SQR;
    }
}

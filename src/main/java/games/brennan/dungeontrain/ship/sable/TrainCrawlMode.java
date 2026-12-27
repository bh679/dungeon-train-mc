package games.brennan.dungeontrain.ship.sable;

/**
 * A player's Train Crawl choice (Options &gt; Dungeon Train &gt; General).
 *
 * <p>{@link #FIXED} is on trial beside the two choices players already had: it stays a choice of
 * its own until players have tried it, so {@link #ON} keeps behaving exactly as it always did.</p>
 */
public enum TrainCrawlMode {
    /** Sable decides, as it always has: a jump under a low block or a run at one can drop the player prone. */
    ON,
    /** The player stays standing whenever they fit. */
    OFF,
    /**
     * Crawls only by pressing forward, never by a hit or the train's own motion, and in more
     * places than {@link #ON}: a sprint started beside a low gap in
     * the train crawls under it from any side, on the train or off it ({@link TrainCrawlEntry}).
     */
    FIXED;

    private static final TrainCrawlMode[] VALUES = values();

    /** The mode two saved switches stand for: {@code enabled} off wins, then {@code fixed}. */
    public static TrainCrawlMode of(boolean enabled, boolean fixed) {
        if (!enabled) return OFF;
        return fixed ? FIXED : ON;
    }

    /** The mode a network id stands for. Anything unknown reads as {@link #ON}, the default. */
    public static TrainCrawlMode byId(int id) {
        return id >= 0 && id < VALUES.length ? VALUES[id] : ON;
    }

    /** The id sent over the network. */
    public int id() {
        return ordinal();
    }

    /** Whether low train blocks may drop the player into a crawl at all. */
    public boolean crawls() {
        return this != OFF;
    }
}

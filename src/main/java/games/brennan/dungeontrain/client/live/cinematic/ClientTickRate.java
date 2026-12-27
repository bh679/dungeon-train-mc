package games.brennan.dungeontrain.client.live.cinematic;

/**
 * The world's tick speed as this computer can see it, for servers that do not say.
 *
 * <p>A remote server never tells a player's computer how fast it is ticking. The world clock does:
 * the client counts it forward itself twenty times a second and the server corrects it every
 * second, so over a few seconds it advances at the server's real speed. This keeps the last five
 * seconds of (wall clock, world clock) pairs and divides one by the other.</p>
 */
public final class ClientTickRate {

    static final int WINDOW = 100;
    /** Fewer seconds than this on record is not a measurement yet. */
    static final double MIN_SECONDS = 3.0;
    private static final double FULL_SPEED = 20.0;

    private final long[] nanos = new long[WINDOW];
    private final long[] gameTimes = new long[WINDOW];
    private int count;
    private int head;

    /** Once per client tick. */
    public void sample(long nowNanos, long gameTime) {
        if (count > 0) {
            long last = gameTimes[(head + WINDOW - 1) % WINDOW];
            // Another world, or a clock set by hand: what is on record no longer describes this one.
            if (gameTime < last - 40 || gameTime > last + 400) reset();
        }
        nanos[head] = nowNanos;
        gameTimes[head] = gameTime;
        head = (head + 1) % WINDOW;
        if (count < WINDOW) count++;
    }

    public void reset() {
        count = 0;
        head = 0;
    }

    /** Ticks a second over the window, at most 20; -1 while there is too little on record. */
    public double tps() {
        if (count < 2) return -1;
        int oldest = (head + WINDOW - count) % WINDOW;
        int newest = (head + WINDOW - 1) % WINDOW;
        double seconds = (nanos[newest] - nanos[oldest]) / 1e9;
        if (seconds < MIN_SECONDS) return -1;
        double ticks = gameTimes[newest] - gameTimes[oldest];
        return Math.max(0, Math.min(FULL_SPEED, ticks / seconds));
    }
}

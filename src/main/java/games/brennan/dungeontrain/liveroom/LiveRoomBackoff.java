package games.brennan.dungeontrain.liveroom;

/**
 * How long to wait before trying the relay again: 1 s, then double each time, never over 30 s.
 * {@link #reset} when the relay answers. Not thread-safe: one thread owns it.
 */
public final class LiveRoomBackoff {

    public static final long FIRST_MS = 1_000;
    public static final long MOST_MS = 30_000;

    private final long firstMs;
    private final long mostMs;
    private long nextMs;

    public LiveRoomBackoff() {
        this(FIRST_MS, MOST_MS);
    }

    public LiveRoomBackoff(long firstMs, long mostMs) {
        if (firstMs <= 0 || mostMs < firstMs) {
            throw new IllegalArgumentException("need 0 < first <= most, got " + firstMs + " and " + mostMs);
        }
        this.firstMs = firstMs;
        this.mostMs = mostMs;
        this.nextMs = firstMs;
    }

    /** The wait before the next try, and step up for the one after. */
    public long next() {
        long wait = nextMs;
        nextMs = Math.min(mostMs, nextMs * 2);
        return wait;
    }

    public void reset() {
        nextMs = firstMs;
    }
}

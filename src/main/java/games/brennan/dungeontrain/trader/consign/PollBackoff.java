package games.brennan.dungeontrain.trader.consign;

/**
 * How long an open window waits before reading the market again: soon after anything changed, then
 * longer each time a read finds nothing new. Pure, for tests.
 */
final class PollBackoff {

    /** Ticks between reads: 3 s, then 6 s, 12 s, and at most 30 s while nothing changes. */
    static final int[] STEPS = {60, 120, 240, 600};

    private int step;

    /** Ticks until the next read. */
    int interval() {
        return STEPS[step];
    }

    /** A read finished: back to the shortest wait if it found a change, else wait longer. */
    void onRead(boolean changed) {
        step = changed ? 0 : Math.min(step + 1, STEPS.length - 1);
    }

    /** A read failed (market unreachable or refused): try again at the shortest wait until it answers. */
    void onFailedRead() {
        step = 0;
    }

    /** Something happened in the window (an action): read again at the shortest wait. */
    void reset() {
        step = 0;
    }
}

package games.brennan.dungeontrain.client.dhperf;

import games.brennan.dungeontrain.client.perf.FrameTimeWindow;

/**
 * Collects one window of real play for {@link DhPerformanceLadder}: the median frame rate and the
 * server's average tick.
 *
 * <p>The caller decides what counts as real play and simply does not feed frames that are not (paused,
 * a screen open, the window unfocused, the intro, a place where Distant Horizons is hidden anyway). The
 * window is therefore measured in <em>played</em> time, the sum of the frames fed in, and takes longer
 * than its length on the clock whenever the player stops.</p>
 *
 * <p>No Minecraft or Distant Horizons types, so it is unit tested on a bare JVM.</p>
 */
public final class DhPerformanceSampler {

    /** How much played time one window needs. */
    public static final long WINDOW_NS = 30_000_000_000L;
    /** A frame longer than this is a loading stall, not a frame rate: it is left out. */
    static final long MAX_FRAME_NS = 2_000_000_000L;

    private final long windowNs;
    private final FrameTimeWindow frames = new FrameTimeWindow();
    private long playedNs;
    private double tickMsSum;
    private long tickSamples;
    private int slowTickWindows;

    public DhPerformanceSampler() {
        this(WINDOW_NS);
    }

    public DhPerformanceSampler(long windowNs) {
        this.windowNs = Math.max(1L, windowNs);
    }

    /** One frame of real play took {@code ns}. */
    public void frame(long ns) {
        if (ns <= 0 || ns > MAX_FRAME_NS) return;
        frames.record(ns, false);
        playedNs += ns;
    }

    /** The server's average tick right now, in milliseconds. Not called by a multiplayer guest. */
    public void tick(double avgTickMs) {
        if (avgTickMs <= 0) return;
        tickMsSum += avgTickMs;
        tickSamples++;
    }

    public boolean ready() {
        return playedNs >= windowNs;
    }

    /** Throws away the window in progress, e.g. after Distant Horizons was just changed. */
    public void restart() {
        frames.drain();
        playedNs = 0;
        tickMsSum = 0;
        tickSamples = 0;
    }

    /** Forgets the run of slow windows as well, for a new world. */
    public void reset() {
        restart();
        slowTickWindows = 0;
    }

    /**
     * Reads the finished window and starts the next.
     *
     * @param fpsCap see {@link DhPerformanceLadder.Sample#fpsCap()}
     */
    public DhPerformanceLadder.Sample drain(double fpsCap) {
        FrameTimeWindow.Snapshot snapshot = frames.drain();
        double medianFps = snapshot.p50Ms() > 0 ? 1000.0 / snapshot.p50Ms() : 0;
        double avgTickMs = tickSamples > 0 ? tickMsSum / tickSamples : -1;
        slowTickWindows = DhPerformanceLadder.slowTick(avgTickMs) ? slowTickWindows + 1 : 0;
        playedNs = 0;
        tickMsSum = 0;
        tickSamples = 0;
        return new DhPerformanceLadder.Sample(medianFps, fpsCap, avgTickMs, slowTickWindows);
    }
}

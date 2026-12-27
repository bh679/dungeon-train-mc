package games.brennan.dungeontrain.client.perf.help;

import games.brennan.dungeontrain.perfhelp.PerfMeasure;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * The last {@link #KEEP_SECONDS} of play, always running, so advice given on the death screen can still say how the
 * game ran in the life that just ended. No Minecraft types.
 */
final class FrameHistory {

    static final int KEEP_SECONDS = 120;
    static final int MIN_SECONDS = 30;
    private static final int SLICE_SECONDS = 10;
    /** Play from longer ago than this says nothing about now. */
    static final long STALE_MS = 30 * 60 * 1000L;

    private final Deque<FrameTally> slices = new ArrayDeque<>();
    private long lastFrameMs;

    void frame(long ns, long nowMs) {
        if (nowMs - lastFrameMs > STALE_MS) slices.clear();
        lastFrameMs = nowMs;
        current().frame(ns);
    }

    void tick(double avgTickMs) {
        if (!slices.isEmpty()) slices.peekLast().tick(avgTickMs);
    }

    private FrameTally current() {
        if (slices.isEmpty() || slices.peekLast().seconds() >= SLICE_SECONDS) {
            slices.addLast(new FrameTally());
            if (slices.size() > KEEP_SECONDS / SLICE_SECONDS) slices.removeFirst();
        }
        return slices.peekLast();
    }

    @Nullable
    PerfMeasure measure(int cap, long nowMs) {
        if (nowMs - lastFrameMs > STALE_MS) return null;
        FrameTally all = new FrameTally();
        slices.forEach(all::add);
        return all.measure(MIN_SECONDS, cap);
    }
}

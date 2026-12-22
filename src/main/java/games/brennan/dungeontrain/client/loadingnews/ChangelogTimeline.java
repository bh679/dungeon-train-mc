package games.brennan.dungeontrain.client.loadingnews;

/**
 * When each changelog line is on the loading screen, from the shared loading clock. Pure: no
 * Minecraft, so the timing rules are unit-tested.
 *
 * <p>A looping timeline ({@code ONLY}) starts over after its last line; a one-shot timeline
 * ({@code ON}) ends, and {@link #indexAt} then answers -1 so the stories take over.</p>
 */
public final class ChangelogTimeline {

    static final long MIN_LINE_MS = 2500;
    static final long MAX_LINE_MS = 12000;
    static final long BASE_LINE_MS = 1200;
    static final long PER_CHAR_MS = 55;

    private final long[] ends;
    private final boolean loop;

    public ChangelogTimeline(long[] durationsMs, boolean loop) {
        this.ends = new long[durationsMs.length];
        long running = 0;
        for (int i = 0; i < durationsMs.length; i++) {
            running += Math.max(1, durationsMs[i]);
            ends[i] = running;
        }
        this.loop = loop;
    }

    /** How long a changelog line stays up: a changelog line is longer than a story line, so it gets more time. */
    public static long lineMs(String text) {
        return Math.max(MIN_LINE_MS, Math.min(MAX_LINE_MS, BASE_LINE_MS + PER_CHAR_MS * text.length()));
    }

    public int size() {
        return ends.length;
    }

    public long totalMs() {
        return ends.length == 0 ? 0 : ends[ends.length - 1];
    }

    /** The line on screen at {@code t} ms, or -1 once a one-shot timeline has ended (or is empty). */
    public int indexAt(long t) {
        if (ends.length == 0) return -1;
        long total = totalMs();
        if (t >= total) {
            if (!loop) return -1;
            t %= total;
        }
        for (int i = 0; i < ends.length; i++) {
            if (t < ends[i]) return i;
        }
        return ends.length - 1;
    }

    /** Lines that have had their full time on screen by {@code t}, counting the first pass only. */
    public int completedAt(long t) {
        int done = 0;
        for (long end : ends) {
            if (t >= end) done++;
        }
        return done;
    }

    /** When page {@code i} first comes on, from the start of the first pass. */
    public long startOf(int i) {
        if (i <= 0 || ends.length == 0) return 0;
        return ends[Math.min(i, ends.length) - 1];
    }

    /** When the line on screen at {@code t} comes off; {@code t} itself once a one-shot timeline has ended. */
    public long endOfLineAt(long t) {
        int i = indexAt(t);
        if (i < 0) return t;
        long total = totalMs();
        long lap = loop ? (t / total) * total : 0;
        return lap + ends[i];
    }
}

package games.brennan.dungeontrain.perf;

/**
 * Adds up what starting new chunks ({@code LevelChunk.postProcessGeneration}) cost in one pass of
 * the server loop, and remembers the slowest chunk.
 *
 * <p>Work in one chunk can load and start another before it returns. Only the outermost chunk is
 * timed, so nothing is counted twice; the inner ones show up in {@link Totals#nested}.</p>
 *
 * <p>Server thread only; not thread-safe. Minecraft-free, unit-tested.</p>
 */
final class ChunkPromotionTally {

    /** One chunk taking this long is worth a line. */
    static final long SLOW_CHUNK_NANOS = 100_000_000L;
    /** One server loop spending this long on new chunks is worth a line. */
    static final long SLOW_LOOP_NANOS = 250_000_000L;

    /** Running work counts; the cost of a chunk is the difference between two of these. */
    record Work(long fluidTicked, long fluidSkipped, long shapeUpdates) {
        static final Work NONE = new Work(0, 0, 0);

        Work minus(Work earlier) {
            return new Work(fluidTicked - earlier.fluidTicked, fluidSkipped - earlier.fluidSkipped,
                shapeUpdates - earlier.shapeUpdates);
        }

        Work plus(Work other) {
            return new Work(fluidTicked + other.fluidTicked, fluidSkipped + other.fluidSkipped,
                shapeUpdates + other.shapeUpdates);
        }
    }

    /** One loop's cost. {@code worst*} describe its slowest chunk. */
    record Totals(int chunks, int nested, long nanos, Work work,
                  long worstNanos, long worstChunk, String worstDimension, Work worstWork) {
        boolean isSlow() {
            return worstNanos >= SLOW_CHUNK_NANOS || nanos >= SLOW_LOOP_NANOS;
        }
    }

    private static final Totals EMPTY = new Totals(0, 0, 0, Work.NONE, 0, 0, "", Work.NONE);

    private Totals totals = EMPTY;
    private int depth;
    private long startedAt;
    private Work workAtStart = Work.NONE;

    void begin(long nowNanos, Work work) {
        if (depth++ > 0) return;
        startedAt = nowNanos;
        workAtStart = work;
    }

    void end(long nowNanos, Work work, long chunk, String dimension) {
        if (depth == 0) return; // its begin was dropped by takeLoop
        depth--;
        if (depth > 0) {
            totals = new Totals(totals.chunks + 1, totals.nested + 1, totals.nanos, totals.work,
                totals.worstNanos, totals.worstChunk, totals.worstDimension, totals.worstWork);
            return;
        }
        long nanos = nowNanos - startedAt;
        Work done = work.minus(workAtStart);
        boolean worst = nanos > totals.worstNanos;
        totals = new Totals(totals.chunks + 1, totals.nested, totals.nanos + nanos, totals.work.plus(done),
            worst ? nanos : totals.worstNanos, worst ? chunk : totals.worstChunk,
            worst ? dimension : totals.worstDimension, worst ? done : totals.worstWork);
    }

    /** This loop's totals, starting the next one from zero. Also clears a chunk that threw before it ended. */
    Totals takeLoop() {
        Totals taken = totals;
        totals = EMPTY;
        depth = 0;
        return taken;
    }
}

package games.brennan.dungeontrain.difficulty;

/**
 * A time limit on structure searches that run off the server thread.
 *
 * <p>Async Locator Refined moves explorer-map, dolphin, Eye of Ender and {@code /locate} searches to background
 * threads, but it also wraps {@code StructureCheck.checkStart} and {@code onStructureLoad} in
 * {@code synchronized(StructureCheck)}. The search calls {@code checkStart} once per candidate; the server thread calls
 * {@code onStructureLoad} for every chunk that finishes structure starts, which is constant ahead of the moving train.
 * In DT's world a search that finds nothing (an ocean monument far along the track: up to ~40,000 candidates, each
 * sampling DT's biome source in a 29-block radius) held that lock for 29 minutes and kept the server thread waiting
 * 1-9 s at a time (v0.2311.0). ALR's {@code withTimeout}/{@code cancel} cannot stop it: vanilla's search loop never
 * checks for interruption.</p>
 *
 * <p>So {@code ChunkGeneratorSearchBudgetMixin} starts this limit when a background search begins, and once it is spent
 * every remaining candidate answers "nothing here" without touching the lock. The search then returns {@code null},
 * which ALR already handles: a trade map goes out of stock, a chest map stays blank.</p>
 *
 * <p>The state is per thread. The clock is passed in so the limit can be unit tested.</p>
 */
public final class StructureSearchBudget {

    /**
     * How long a background search may run, in ms. In 21 days of lag reports successful searches took 0.3-8.4 s,
     * with one outlier of 33 s. The JVM property {@code dungeontrain.structureSearchBudgetMs} overrides it (tests that
     * need the give-up path without a search that really finds nothing).
     */
    public static final long SEARCH_BUDGET_MS = Math.max(1L, Long.getLong("dungeontrain.structureSearchBudgetMs", 10_000L));

    /** No search running on this thread. */
    private static final long NONE = Long.MIN_VALUE;

    private static final ThreadLocal<long[]> STATE = ThreadLocal.withInitial(() -> new long[] {NONE, 0L});

    private StructureSearchBudget() {}

    /** Starts the limit for a search beginning now on this thread, replacing any stale one. */
    public static void begin(long nowMs) {
        long[] state = STATE.get();
        state[0] = nowMs + SEARCH_BUDGET_MS;
        state[1] = 0L;
    }

    /**
     * True when a search is running on this thread and its limit has run out. The first true marks the search as
     * cut, for {@link #wasCut()}.
     */
    public static boolean isSpent(long nowMs) {
        long[] state = STATE.get();
        if (state[0] == NONE || nowMs < state[0]) return false;
        state[1] = 1L;
        return true;
    }

    /** True when the current search was cut short by the limit. */
    public static boolean wasCut() {
        return STATE.get()[1] != 0L;
    }

    /** Ends the limit on this thread: later structure checks here run normally. */
    public static void end() {
        long[] state = STATE.get();
        state[0] = NONE;
        state[1] = 0L;
    }
}

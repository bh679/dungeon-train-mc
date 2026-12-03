package games.brennan.dungeontrain.client.snapshot;

/**
 * Which ride photo to offload next. Pure (no Minecraft types) so the rule is unit-tested.
 *
 * <p>Oldest first, but a photo whose disk write has failed yields to ones that have failed less, so one
 * bad photo cannot hold up the queue; a photo that has failed {@code maxFailures} times is not tried
 * again and simply stays in memory under the in-memory cap.</p>
 */
public final class OffloadOrder {

    /** Disk writes a photo may fail before offloading it is given up. */
    public static final int MAX_FAILURES = 3;

    private OffloadOrder() {}

    /**
     * @param candidate oldest → newest; {@code true} where the photo may be offloaded now
     * @param failures  failed write count per photo, same order and length
     * @return the index to offload next, or {@code -1} when none qualifies
     */
    public static int pick(boolean[] candidate, int[] failures, int maxFailures) {
        int best = -1;
        for (int i = 0; i < candidate.length; i++) {
            if (!candidate[i] || failures[i] >= maxFailures) continue;
            if (best < 0 || failures[i] < failures[best]) best = i; // strict: ties keep the oldest
        }
        return best;
    }
}

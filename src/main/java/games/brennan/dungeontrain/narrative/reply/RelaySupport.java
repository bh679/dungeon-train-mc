package games.brennan.dungeontrain.narrative.reply;

/**
 * Whether the relay keeps reply chains, learned from its answers. Two readings:
 * <ul>
 *   <li>{@link #uploadAllowed()}: strict. False from the first answer that is not in the reply shape (a
 *       404, or a 2xx with no {@code books} array) until the next one that is, so a reply is never
 *       uploaded to a relay that would put it in everyone's loot with no chain gate.</li>
 *   <li>{@link #fetchesEnabled()}: tolerant. Once the relay has answered in the reply shape, one odd
 *       answer does not turn mail and unlocked replies off for everyone: only {@link #FAILURES_TO_DROP}
 *       in a row do, and then it is asked again every {@link #REPROBE_MS}.</li>
 * </ul>
 * Network errors and other HTTP codes say nothing either way.
 */
public final class RelaySupport {

    static final int FAILURES_TO_DROP = 3;
    /** Re-ask a relay that knew replies before. */
    static final long REPROBE_MS = 60_000L;
    /** Re-ask a relay that never has. */
    static final long PROBE_NEVER_MS = 600_000L;

    private Boolean strict;
    private boolean ever;
    private int failures;
    private long lastProbe = Long.MIN_VALUE;

    /** An answer in the reply shape. */
    public synchronized void good() {
        strict = Boolean.TRUE;
        ever = true;
        failures = 0;
    }

    /** A 404, or a 2xx without a {@code books} array. */
    public synchronized void bad() {
        strict = Boolean.FALSE;
        failures++;
    }

    public synchronized boolean uploadAllowed() {
        return Boolean.TRUE.equals(strict);
    }

    public synchronized boolean probed() {
        return strict != null;
    }

    public synchronized boolean fetchesEnabled() {
        return Boolean.TRUE.equals(strict) || (ever && failures < FAILURES_TO_DROP);
    }

    /** While fetches are off: is it time to ask again? Claims the probe when it is. */
    public synchronized boolean claimProbe(long now) {
        if (fetchesEnabled()) return false;
        long interval = ever ? REPROBE_MS : PROBE_NEVER_MS;
        if (lastProbe != Long.MIN_VALUE && now - lastProbe < interval) return false;
        lastProbe = now;
        return true;
    }
}

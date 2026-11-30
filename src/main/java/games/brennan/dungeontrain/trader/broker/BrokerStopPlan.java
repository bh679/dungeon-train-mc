package games.brennan.dungeontrain.trader.broker;

import java.util.function.IntPredicate;

/**
 * Where the train's guaranteed <b>broker stops</b> sit: carriages whose contents are forced to the
 * {@link #BROKER_STOP_CONTENTS market} room with a consignment broker seated in it, so a broker is
 * never more than {@link #MAX_GAP} carriages away. Brokers that roll naturally in market rooms only
 * shorten the gap.
 *
 * <p>Same shape as {@code train.RestStopPlan}: stop {@code k} opens a window at
 * {@code k * SPACING + jitter(seed, k)} and the stop is the first eligible carriage in it. Pure in
 * {@code (seed, carriageIndex)}, so walking back over a stretch re-places the same broker, and every
 * player on a server meets the same broker in the same carriage. A carriage a rest stop claims is not
 * eligible, so the broker moves to the next room-sized shell of its window.</p>
 */
public final class BrokerStopPlan {

    /** Carriages between broker-stop windows. */
    public static final int SPACING = 80;
    /** Seeded nudge added to each window's start, {@code [0, JITTER)}. */
    public static final int JITTER = 12;
    /** Carriages a window spans, looking for an eligible shell. */
    public static final int WINDOW = 8;
    /** Brennan's rule: a broker at least every this many carriages. */
    public static final int MAX_GAP = 100;

    /** The room a broker stop is forced to: the existing market, whose trader cells seat them. */
    public static final String BROKER_STOP_CONTENTS = "market";

    /** Decorrelates the jitter from rest stops and every other {@code (seed, index)} roll. */
    private static final long SALT = 0xB40C_E85A_11E5_7A11L;

    private BrokerStopPlan() {}

    /** First carriage index of broker-stop window {@code k}. */
    public static int windowStart(long seed, int k) {
        return Math.multiplyExact(k, SPACING) + jitter(seed, k);
    }

    /** Index of the window that may hold {@code carriageIndex}, or {@code null} if none does. */
    public static Integer windowOf(long seed, int carriageIndex) {
        int k = Math.floorDiv(carriageIndex, SPACING);
        int start = windowStart(seed, k);
        return carriageIndex >= start && carriageIndex < start + WINDOW ? k : null;
    }

    /**
     * Whether {@code carriageIndex} is a broker stop: it sits in a window, is itself eligible, and no
     * earlier carriage of the same window is. {@code eligible} answers for any index (room-sized,
     * not a rest stop, allowed by the shell).
     */
    public static boolean isBrokerStop(long seed, int carriageIndex, IntPredicate eligible) {
        Integer k = windowOf(seed, carriageIndex);
        if (k == null || !eligible.test(carriageIndex)) return false;
        for (int i = windowStart(seed, k); i < carriageIndex; i++) {
            if (eligible.test(i)) return false;
        }
        return true;
    }

    private static int jitter(long seed, int k) {
        return (int) Math.floorMod(BrokerIdentity.mix(seed ^ SALT, k), (long) JITTER);
    }
}

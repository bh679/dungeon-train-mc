package games.brennan.dungeontrain.train;

import java.util.function.LongPredicate;

/**
 * Where the train's <b>black carriages</b> stand: never more than one per {@link #MIN_GAP} carriage
 * groups, never fewer than one per {@link #MAX_GAP}.
 *
 * <p>Groups are split into windows of {@link #WINDOW} groups. Each window holds exactly one black
 * group, at a seeded offset in {@code [0, MAX_OFFSET]}, and inside it one seeded slot is the black
 * carriage. Two consecutive black groups are {@code WINDOW + o2 - o1} apart, so with
 * {@code WINDOW = 6} and {@code MAX_OFFSET = 4} every gap is in {@code [2, 10]}.</p>
 *
 * <p>A portal group cannot hold a black carriage, so the pick moves to the next group of the window
 * that is not one (or, past the last candidate, the nearest earlier one), staying inside
 * {@code [0, MAX_OFFSET]} and so inside both bounds. A window whose
 * every candidate is a portal group gets no black carriage (portals sit at least five groups apart,
 * so that never happens with the shipped rates).</p>
 *
 * <p>The {@code black} weight in {@code templates/weights.json} is an on/off switch for this plan:
 * above 0 the plan runs, 0 turns black carriages off. Its value no longer sets the rate, and the
 * ordinary weighted draw never picks {@code black}.</p>
 *
 * <p>Pure in {@code (seed, carriageIndex, groupSize)}: walking back over a stretch re-places the same
 * carriages, and negative indices follow the same rule.</p>
 */
public final class BlackCarriagePlan {

    /** The carriage template this plan places. */
    public static final String VARIANT_ID = "black";
    /** The room every black carriage carries (the Ender Chest room); no room, no black carriage. */
    public static final String CONTENTS_ID = "ender";
    /** Groups per window; each window holds one black group. */
    public static final int WINDOW = 6;
    /** Highest offset of the black group inside its window. */
    public static final int MAX_OFFSET = 4;
    /** Brennan's rule: no more than one black carriage per this many groups. */
    public static final int MIN_GAP = WINDOW - MAX_OFFSET;
    /** Brennan's rule: at least one black carriage every this many groups. */
    public static final int MAX_GAP = WINDOW + MAX_OFFSET;

    /** Decorrelates these rolls from every other {@code (seed, index)} roll. */
    private static final long SALT = 0xB1AC_CA22_1A6EL;

    private BlackCarriagePlan() {}

    /** Whether {@code carriageIndex} is a black carriage, with no portal groups to avoid. */
    public static boolean isBlack(long seed, int carriageIndex, int groupSize) {
        return isBlack(seed, carriageIndex, groupSize, g -> false);
    }

    /**
     * Whether {@code carriageIndex} is a black carriage. {@code portalGroup} answers, for a group
     * ordinal, whether that group holds a portal.
     */
    public static boolean isBlack(long seed, int carriageIndex, int groupSize, LongPredicate portalGroup) {
        int size = Math.max(1, groupSize);
        long group = Math.floorDiv((long) carriageIndex, size);
        Long black = blackGroupOfWindow(seed, Math.floorDiv(group, WINDOW), portalGroup);
        if (black == null || black != group) return false;
        return Math.floorMod(carriageIndex, size) == slotOf(seed, group, size);
    }

    /** The black group ordinal of window {@code window}, or {@code null} when every candidate is a portal group. */
    public static Long blackGroupOfWindow(long seed, long window, LongPredicate portalGroup) {
        long start = window * WINDOW;
        int offset = (int) Math.floorMod(mix(seed, window), (long) (MAX_OFFSET + 1));
        for (int o = offset; o <= MAX_OFFSET; o++) {
            if (!portalGroup.test(start + o)) return start + o;
        }
        for (int o = offset - 1; o >= 0; o--) {
            if (!portalGroup.test(start + o)) return start + o;
        }
        return null;
    }

    /** The black carriage's slot inside its group. */
    static int slotOf(long seed, long group, int groupSize) {
        return (int) Math.floorMod(mix(seed ^ 0x5107L, group), (long) Math.max(1, groupSize));
    }

    private static long mix(long seed, long index) {
        long h = seed ^ SALT ^ (index * 0x9E3779B97F4A7C15L);
        h = (h ^ (h >>> 33)) * 0xFF51AFD7ED558CCDL;
        h = (h ^ (h >>> 33)) * 0xC4CEB9FE1A85EC53L;
        return h ^ (h >>> 33);
    }
}

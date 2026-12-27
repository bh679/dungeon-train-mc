package games.brennan.dungeontrain.train;

/**
 * The carriage indices a spot on the train belongs to, {@code lo..hi} inclusive. Inside a carriage
 * that is the one carriage; on the flatbeds at a group's end it is the carriage on either side of
 * that seam, because the two flatbeds between groups join both neighbours rather than being a room
 * of their own. Pure.
 */
public record CarriageSpan(int lo, int hi) {

    /**
     * The span for an unclamped carriage index {@code rawPIdx} read in a group anchored at
     * {@code anchor} holding {@code groupSize} carriages: past either end means the flatbeds there.
     */
    public static CarriageSpan of(int rawPIdx, int anchor, int groupSize) {
        int last = anchor + Math.max(1, groupSize) - 1;
        if (rawPIdx < anchor) return new CarriageSpan(anchor - 1, anchor);
        if (rawPIdx > last) return new CarriageSpan(last, last + 1);
        return new CarriageSpan(rawPIdx, rawPIdx);
    }

    /** How many carriages separate the nearest ends of the two spans; {@code 0} when they share one. */
    public long carriagesApart(CarriageSpan other) {
        long gap = Math.max((long) lo, other.lo) - Math.min((long) hi, other.hi);
        return Math.max(0L, gap);
    }
}

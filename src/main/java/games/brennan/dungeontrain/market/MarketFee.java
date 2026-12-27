package games.brennan.dungeontrain.market;

/**
 * The consignment trader's cut for listing an item, in emeralds.
 *
 * <p>3% of the item's value, doubled for every listing the seller already has open, rounded up, and
 * never less than {@link #MIN_EMERALDS} emeralds. Elytras (alone or inside a box) are charged
 * {@value #ELYTRA_PERCENT}% of their worth instead, doubled the same way. It is paid when the item is left with him and kept even if the item
 * never sells. A shulker box or bundle is valued as itself plus everything inside it.</p>
 *
 * <pre>
 *   open before:  0   1   2    3    4    5    6     7     8     9
 *   cut:          3%  6%  12%  24%  48%  96%  192%  384%  768%  1536%
 * </pre>
 */
public final class MarketFee {

    /** The most listings a player can have open at once. */
    public static final int MAX_OPEN_LISTINGS = 10;

    /** The least a listing ever costs, in emeralds. */
    public static final int MIN_EMERALDS = 10;

    /** The base cut, as a whole percentage. */
    public static final int BASE_PERCENT = 3;

    /** The base cut on an elytra's worth, as a whole percentage. */
    public static final int ELYTRA_PERCENT = 100;

    /** Trade Everything values are in sixteenths of an emerald. */
    public static final int SIXTEENTHS_PER_EMERALD = 16;

    private MarketFee() {}

    /**
     * Emeralds owed to list an item worth {@code valueSixteenths} when {@code openBefore} listings are
     * already open. {@code -1} when the seller is at the limit. An unvalued item costs {@link #MIN_EMERALDS}.
     */
    public static int emeralds(long valueSixteenths, int openBefore) {
        return emeralds(valueSixteenths, 0, openBefore);
    }

    /**
     * As {@link #emeralds(long, int)}, where {@code elytraSixteenths} of the value is elytras, charged
     * {@link #ELYTRA_PERCENT}% instead of {@link #BASE_PERCENT}%.
     */
    public static int emeralds(long valueSixteenths, long elytraSixteenths, int openBefore) {
        if (openBefore < 0 || openBefore >= MAX_OPEN_LISTINGS) return -1;
        long value = Math.max(0, valueSixteenths);
        long elytra = Math.min(value, Math.max(0, elytraSixteenths));
        long owed;
        try {
            // ceil((rest × 3% + elytra × 100%) × 2^open ÷ 16) in exact integers: numerator / (100 × 16).
            long weighted = Math.addExact(Math.multiplyExact(value - elytra, BASE_PERCENT),
                Math.multiplyExact(elytra, ELYTRA_PERCENT));
            long numerator = Math.multiplyExact(weighted, 1L << openBefore);
            long denominator = 100L * SIXTEENTHS_PER_EMERALD;
            owed = numerator / denominator + (numerator % denominator == 0 ? 0 : 1);
        } catch (ArithmeticException overflow) {
            owed = Integer.MAX_VALUE;
        }
        return (int) Math.max(MIN_EMERALDS, Math.min(Integer.MAX_VALUE, owed));
    }

    /** The cut as a percentage for {@code openBefore} open listings (for the screen). */
    public static int percent(int openBefore) {
        if (openBefore < 0 || openBefore >= MAX_OPEN_LISTINGS) return -1;
        return BASE_PERCENT << openBefore;
    }
}

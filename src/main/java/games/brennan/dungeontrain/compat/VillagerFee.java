package games.brennan.dungeontrain.compat;

/**
 * The villager's cut on dear items. Trade Everything keeps a flat 25% of whatever it buys, and gear
 * value has no ceiling ({@link GearValueFormula}), so strong gear from deep in the train sold for
 * hundreds of emeralds. Up to {@value #FLAT_UP_TO_EMERALDS} emeralds of value nothing changes; above
 * that the payout grows only as {@code value ^ }{@value #PAYOUT_CURVE}, so the cut climbs with the price:
 *
 * <pre>
 *   worth:   64   128   256   512   1000   2000
 *   cut:    25%   43%   57%   67%    75%    81%
 * </pre>
 *
 * <p>The payout climbs without a step, so a dearer item never sells for less than a cheaper one. Only what villagers pay goes through
 * here ({@code TradePricerFeeMixin}); the item's value everywhere else is untouched.</p>
 *
 * <p>Pure: no Minecraft classes, so it is unit-tested without a bootstrap.</p>
 */
public final class VillagerFee {

    /**
     * Value, in emeralds, up to which only the flat cut applies. A payout stated in emeralds that
     * lands above it is priced through {@link #valueCountedAs}, so it stays exact.
     */
    static final int FLAT_UP_TO_EMERALDS = 64;

    /** How fast the payout grows past that: 1 would be the flat cut, 0 a hard ceiling. */
    static final double PAYOUT_CURVE = 0.6;

    /** Trade Everything's internal value units (256ths of an emerald). */
    static final int UNITS_PER_EMERALD = 256;

    private VillagerFee() {}

    /**
     * What a villager counts an item worth {@code valueUnits} as when buying it, before Trade
     * Everything takes its flat cut. Never above {@code valueUnits}.
     */
    public static int countedUnits(int valueUnits) {
        int flat = FLAT_UP_TO_EMERALDS * UNITS_PER_EMERALD;
        if (valueUnits <= flat) return valueUnits;
        return (int) Math.round(flat * Math.pow((double) valueUnits / flat, PAYOUT_CURVE));
    }

    /** The smallest value that {@link #countedUnits} counts as at least {@code counted}. */
    static int valueCountedAs(int counted) {
        int flat = FLAT_UP_TO_EMERALDS * UNITS_PER_EMERALD;
        if (counted <= flat) return counted;
        int value = (int) Math.round(flat * Math.pow((double) counted / flat, 1 / PAYOUT_CURVE));
        while (countedUnits(value) < counted) value++;
        while (countedUnits(value - 1) >= counted) value--;
        return value;
    }
}

package games.brennan.dungeontrain.block.dungeonchest;

import games.brennan.dungeontrain.compat.TradeEverythingBridge;
import net.minecraft.world.item.ArrowItem;
import net.minecraft.world.item.ItemStack;

/**
 * The level a piece of gear leaves the Dungeon Chest free at, and what taking it earlier costs. Both go by what a
 * villager values it at undamaged ({@link #worth}), never by where it was found.
 *
 * <p>The free level climbs with the logarithm of the worth ({@link #freeFrom}): dearer gear is always free later, but
 * ever less so. Taking it earlier costs the worth less its material's discount ({@link DungeonChestDiscounts}) at
 * level 0, dropping fast over the first levels and ever more slowly up to its own ({@link #price}).</p>
 */
public final class DungeonChestLevels {

    /** Trade Everything values items in sixteenths of an emerald. */
    private static final int SIXTEENTHS = 16;
    private static final int PERCENT = 100;
    /** How steeply the price drops at first: 1 is a straight line, and each step up drops it sooner. */
    private static final int PRICE_CURVE = 4;

    /** A price over one part in this many of the bank (5%) is asked about before it is paid. */
    private static final int ASK_ABOVE_PART = 20;

    /** How many levels the free level climbs each time the worth grows about 2.7 times. */
    private static final double CURVE_LEVELS = 20.0;
    /** The worth, in emeralds, the logarithm is measured in: a smaller number makes cheap gear wait longer. */
    private static final double CURVE_WORTH = 10.0;

    private DungeonChestLevels() {}

    /** The level {@code stack} is free at: 0 for arrows, totems, keys and anything no villager would buy. */
    public static int of(ItemStack stack) {
        return isAlwaysFree(stack) ? 0 : freeFrom(worth(stack));
    }

    private static boolean isAlwaysFree(ItemStack stack) {
        return stack.isEmpty() || stack.getItem() instanceof ArrowItem
            || DungeonChestSlots.isTotem(stack) || DungeonChestSlots.isKey(stack);
    }

    /**
     * The level something worth {@code sixteenths} of an emerald is free at: 25 emeralds is free at 25, 100 at 48,
     * 1,000 at 92, 10,000 at 138. Pure.
     */
    static int freeFrom(long sixteenths) {
        double emeralds = Math.max(0, sixteenths) / (double) SIXTEENTHS;
        return (int) Math.round(CURVE_LEVELS * Math.log1p(emeralds / CURVE_WORTH));
    }

    /**
     * What a villager values one of {@code stack} at, in sixteenths of an emerald; 0 or less when none would buy it.
     * Wear is left out, or a nearly broken piece could be taken for little and then repaired.
     */
    private static long worth(ItemStack stack) {
        ItemStack undamaged = stack.copyWithCount(1);
        if (undamaged.isDamaged()) undamaged.setDamageValue(0);
        return TradeEverythingBridge.valueSixteenths(undamaged);
    }

    /** Whether paying {@code price} from {@code bank} is asked about first: more than 5% of it, and covered. */
    public static boolean asksFirst(int price, long bank) {
        return price > 0 && price <= bank && (long) price * ASK_ABOVE_PART > bank;
    }

    /** What {@code stack} costs a player on {@code playerLevel} to take now; 0 once it is free. */
    public static int price(ItemStack stack, int playerLevel) {
        if (isAlwaysFree(stack)) return 0;
        long worth = worth(stack);
        return price(worth * stack.getCount(), DungeonChestDiscounts.percentOff(stack), freeFrom(worth), playerLevel);
    }

    /**
     * What an item worth {@code sixteenths} and free at {@code itemLevel} costs on {@code playerLevel}: its
     * worth less {@code percentOff} at level 0, times the share of the levels still to go to the power of {@link #PRICE_CURVE}. A quarter of
     * the way there it costs about a third of that, halfway a sixteenth. At least one emerald until it is free. Pure.
     */
    static int price(long sixteenths, int percentOff, int itemLevel, int playerLevel) {
        int missing = itemLevel - Math.max(0, playerLevel);
        if (missing <= 0) return 0;
        double share = Math.min(1.0, missing / (double) itemLevel);
        double emeralds = sixteenths * (PERCENT - percentOff) / (double) (SIXTEENTHS * PERCENT) * Math.pow(share, PRICE_CURVE);
        return (int) Math.clamp((long) Math.ceil(emeralds), 1, Integer.MAX_VALUE);
    }
}

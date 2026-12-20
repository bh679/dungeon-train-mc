package games.brennan.dungeontrain.block.dungeonchest;

import games.brennan.dungeontrain.compat.TradeEverythingBridge;
import games.brennan.dungeontrain.difficulty.DifficultyProgression;
import games.brennan.dungeontrain.difficulty.ItemStatLevelScaling;
import games.brennan.dungeontrain.provenance.ItemProvenance;
import net.minecraft.world.item.ArrowItem;
import net.minecraft.world.item.ItemStack;

import java.util.OptionalInt;

/**
 * The level a piece of gear leaves the Dungeon Chest free at, and what taking it earlier costs.
 *
 * <p>An item's level is a share of the level it was found at ({@link ItemProvenance#level}, {@link #freeFrom}), so
 * gear is always free before a player would find it again. The share shrinks the deeper the find was. Gear from
 * before found levels were recorded has its level read back from its stats
 * ({@link ItemStatLevelScaling#levelFromStats}), or strong old gear would be free in every new life.</p>
 *
 * <p>Taking it earlier costs half of what a villager values it at, less the share of the way to its level the player
 * has come.</p>
 */
public final class DungeonChestLevels {

    /** Trade Everything values items in sixteenths of an emerald. */
    private static final int SIXTEENTHS = 16;
    /** At level 0 an item costs one part in this many of its worth: half. */
    private static final int PRICE_PART = 2;

    /** A price over one part in this many of the bank (5%) is asked about before it is paid. */
    private static final int ASK_ABOVE_PART = 20;

    /** The share of its found level a find is free at, before the curve. */
    private static final double START_SHARE = 0.8;
    /** How strongly the logarithm cuts that share. At 1 or less, a deeper find is never free sooner. */
    private static final double CURVE_STRENGTH = 0.5;
    /** The found level the logarithm is measured in: a smaller number starts the cut earlier. */
    private static final double CURVE_LEVELS = 80.0;
    /** Levels taken off the result, so the first few finds are free from the start. */
    private static final int HEAD_START = 5;

    private DungeonChestLevels() {}

    /** The level {@code stack} is free at: 0 for arrows, totems, keys and anything without a level. */
    public static int of(ItemStack stack) {
        if (stack.isEmpty() || stack.getItem() instanceof ArrowItem || DungeonChestSlots.isTotem(stack)) return 0;
        return freeFrom(found(stack));
    }

    /**
     * The level something found at {@code level} is free at: 5 is free at 0, 40 at 22, 150 at 74, 500 at 196. The
     * share never stops shrinking, but ever more slowly.
     */
    static int freeFrom(int level) {
        if (level <= 0) return 0;
        double share = START_SHARE / (1 + CURVE_STRENGTH * Math.log1p(level / CURVE_LEVELS));
        return (int) Math.max(0, Math.round(level * share) - HEAD_START);
    }

    /** The level {@code stack} was found at, read from its stats if it is from before that was recorded. */
    private static int found(ItemStack stack) {
        OptionalInt level = ItemProvenance.level(stack);
        if (level.isPresent()) return level.getAsInt();
        OptionalInt pIdx = ItemProvenance.pIdx(stack);
        return pIdx.isPresent()
            ? DifficultyProgression.positionTier(pIdx.getAsInt()) : ItemStatLevelScaling.levelFromStats(stack);
    }

    /** Whether paying {@code price} from {@code bank} is asked about first: more than 5% of it, and covered. */
    public static boolean asksFirst(int price, long bank) {
        return price > 0 && price <= bank && (long) price * ASK_ABOVE_PART > bank;
    }

    /** What {@code stack} costs a player on {@code playerLevel} to take now; 0 once it is free. */
    public static int price(ItemStack stack, int playerLevel) {
        int itemLevel = of(stack);
        if (itemLevel <= Math.max(0, playerLevel)) return 0;
        int worth = TradeEverythingBridge.valueSixteenths(stack);
        // Nothing to go by (an item Trade Everything won't price): count it as worth an emerald a level.
        long sixteenths = worth > 0 ? (long) worth * stack.getCount() : (long) itemLevel * SIXTEENTHS;
        return price(sixteenths, itemLevel, playerLevel);
    }

    /**
     * What an item worth {@code sixteenths} and free at {@code itemLevel} costs on {@code playerLevel}: half its
     * worth at level 0, falling evenly to nothing at its level. At least one emerald until then. Pure.
     */
    static int price(long sixteenths, int itemLevel, int playerLevel) {
        int missing = itemLevel - Math.max(0, playerLevel);
        if (missing <= 0) return 0;
        return (int) Math.clamp(Math.ceilDiv(sixteenths * missing, (long) itemLevel * SIXTEENTHS * PRICE_PART), 1, Integer.MAX_VALUE);
    }
}

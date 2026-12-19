package games.brennan.dungeontrain.block.dungeonchest;

import games.brennan.dungeontrain.difficulty.DifficultyProgression;
import games.brennan.dungeontrain.provenance.ItemProvenance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ArrowItem;
import net.minecraft.world.item.ItemStack;

import java.util.Map;
import java.util.OptionalInt;

/**
 * The level a piece of gear leaves the Dungeon Chest free at, and what taking it earlier costs.
 *
 * <p>An item's level is the later of two: its material's, a few levels after that material is the most
 * common on mobs ({@code difficulty.ProceduralTiers}), and a little before the level it was found at
 * ({@link ItemProvenance#level}, {@link #freeFrom}). Material alone would let deep, strong gear out early; the find alone would
 * make a lucky first chest pay out in every life.</p>
 */
public final class DungeonChestLevels {

    /** What each missing level costs, in emeralds. */
    public static final int EMERALDS_PER_LEVEL = 2;

    /** Item id prefix to the level that material is free at. Any other material goes by its find alone. */
    private static final Map<String, Integer> MATERIALS = Map.of(
        "stone_", 13,
        "copper_", 15,
        "chainmail_", 23,
        "iron_", 33,
        "diamond_", 45,
        "netherite_", 63);

    /** A price over one part in this many of the bank (5%) is asked about before it is paid. */
    private static final int ASK_ABOVE_PART = 20;

    /** A find is free at least this many levels before the level it was found at. */
    private static final int MIN_HEAD_START = 2;
    /** The head start grows with the square of the found level, over this: 3 levels at 40, 30 at 150... */
    private static final int HEAD_START_CURVE = 750;
    /** ...and is never more than one part in this many of it (20%, reached at 150). */
    private static final int MAX_HEAD_START_PART = 5;

    private DungeonChestLevels() {}

    /** The level {@code stack} is free at: 0 for arrows, totems, keys and anything without a level. */
    public static int of(ItemStack stack) {
        if (stack.isEmpty() || stack.getItem() instanceof ArrowItem || DungeonChestSlots.isTotem(stack)) return 0;
        return Math.max(material(BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath()), freeFrom(found(stack).orElse(0)));
    }

    /** The level of the material an item's id path starts with, or 0. */
    static int material(String path) {
        for (Map.Entry<String, Integer> e : MATERIALS.entrySet()) {
            if (path.startsWith(e.getKey())) return e.getValue();
        }
        return 0;
    }

    /** The level something found at {@code level} is free at: 2 is free at 0, 40 at 37, 150 at 120. */
    static int freeFrom(int level) {
        long curve = Math.ceilDiv((long) level * level, HEAD_START_CURVE);
        long headStart = Math.max(MIN_HEAD_START, Math.min(curve, level / MAX_HEAD_START_PART));
        return (int) Math.max(0, level - headStart);
    }

    /** The level {@code stack} was found at, empty for gear from before either was recorded. */
    private static OptionalInt found(ItemStack stack) {
        OptionalInt level = ItemProvenance.level(stack);
        if (level.isPresent()) return level;
        OptionalInt pIdx = ItemProvenance.pIdx(stack);
        return pIdx.isPresent()
            ? OptionalInt.of(DifficultyProgression.positionTier(pIdx.getAsInt())) : OptionalInt.empty();
    }

    /** Whether paying {@code price} from {@code bank} is asked about first: more than 5% of it, and covered. */
    public static boolean asksFirst(int price, long bank) {
        return price > 0 && price <= bank && (long) price * ASK_ABOVE_PART > bank;
    }

    /** What an item free at {@code itemLevel} costs a player on {@code playerLevel}; 0 once they are there. */
    public static int price(int itemLevel, int playerLevel) {
        return Math.max(0, itemLevel - Math.max(0, playerLevel)) * EMERALDS_PER_LEVEL;
    }
}

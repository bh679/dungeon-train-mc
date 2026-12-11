package games.brennan.dungeontrain.perks.effects.crafter;

import java.util.function.IntUnaryOperator;

/**
 * Enchant Max at the enchanting table, as pure numbers.
 *
 * <ul>
 *   <li><b>Where a roll climbs from.</b> Vanilla can't reach every enchantment's max at the table (a
 *       book tops out at power 36, Sharpness V needs 45, Thorns III 50), so a roll climbs when it lands
 *       on the highest level the table can give that item at full power ({@link #tableTopLevel}), not
 *       only on the vanilla max.</li>
 *   <li><b>Bookshelves.</b> Vanilla stops counting shelf power at {@value #VANILLA_SHELF_CAP}. Climbing
 *       past the table's top needs more than that: power 16 allows +1, and every
 *       {@value #SHELVES_PER_LEVEL} more another level ({@link #shelfLevels}). The ring around a table
 *       fits only 32 plain shelves, which on that curve would stop at +5 while the perk has no rank cap,
 *       so a full ring ({@value #FULL_RING_POWER} power) lifts the shelf limit altogether
 *       ({@link #UNLIMITED}): the perk's whole bonus applies.</li>
 * </ul>
 */
public final class EnchantTableReach {

    /** Vanilla's bookshelf power ceiling ({@code EnchantmentHelper.getEnchantmentCost}). */
    public static final int VANILLA_SHELF_CAP = 15;
    /** Extra shelf power past the cap for each further level. Balancing knob. */
    public static final int SHELVES_PER_LEVEL = 4;
    /** Power of a full ring of plain shelves: 16 spots on each of the 2 layers of {@code EnchantingTableBlock.BOOKSHELF_OFFSETS}. */
    public static final int FULL_RING_POWER = 32;
    /** {@link #shelfLevels} for a full ring: the shelves no longer hold any perk bonus back. */
    public static final int UNLIMITED = Integer.MAX_VALUE;

    /** The table's bottom-row price at 15 shelves, the most power a roll starts from. */
    private static final int TOP_ROW_LEVEL = 30;
    /** Vanilla's widest random swing on the roll power (×1 ± 0.15). */
    private static final float POWER_SWING = 0.15f;

    private EnchantTableReach() {}

    /**
     * The highest power a table roll can reach for an item of this enchantability, as vanilla's
     * {@code selectEnchantment} computes it on the best random draws: {@code 30 + 1 + 2 * (e / 4)},
     * swung up 15% and rounded. 36 for a book, 40 for diamond, 47 for gold.
     */
    public static int tableMaxPower(int enchantability) {
        int e = Math.max(0, enchantability);
        int base = TOP_ROW_LEVEL + 1 + 2 * (e / 4);
        return Math.round(base + base * POWER_SWING);
    }

    /**
     * The highest level (1 to {@code vanillaMax}) whose minimum cost {@code maxPower} reaches; at least 1.
     */
    public static int tableTopLevel(IntUnaryOperator minCost, int vanillaMax, int maxPower) {
        int top = 1;
        for (int level = 1; level <= vanillaMax; level++) {
            if (minCost.applyAsInt(level) <= maxPower) top = level;
        }
        return top;
    }

    /**
     * Levels past the table's top that this much shelf power allows: 0 up to 15, then 16 → 1, 20 → 2,
     * 24 → 3, 28 → 4, and {@link #UNLIMITED} from a full ring ({@value #FULL_RING_POWER}) on.
     */
    public static int shelfLevels(float shelfPower) {
        int power = (int) Math.floor(shelfPower);
        if (power >= FULL_RING_POWER) return UNLIMITED;
        if (power <= VANILLA_SHELF_CAP) return 0;
        return 1 + (power - VANILLA_SHELF_CAP - 1) / SHELVES_PER_LEVEL;
    }

    /**
     * The level a table roll ends at: a roll on the table's top level climbs by the perk's bonus for its
     * group, held to what the shelves allow; any lower roll is untouched.
     */
    public static int rolledLevel(int rolled, int tableTop, int perkBonus, int shelfLevels) {
        int climb = Math.min(Math.max(0, perkBonus), Math.max(0, shelfLevels));
        return climb > 0 && rolled == tableTop ? rolled + climb : rolled;
    }

    /** Whether the table should hint at more shelves: the player has Enchant Max and the shelves hold back its top bonus. */
    public static boolean wantsMoreShelves(int topPerkBonus, int shelfLevels) {
        return topPerkBonus > 0 && shelfLevels < topPerkBonus;
    }
}

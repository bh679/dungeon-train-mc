package games.brennan.dungeontrain.perks.effects.crafter;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayDeque;

/**
 * Per-thread context for the static enchantment code paths that know no player.
 *
 * <p>{@link #pushOwner}/{@link #popOwner} bracket a vanilla call that reads enchantments on behalf of
 * a known entity (an attack, a durability hit, an equipment refresh, a block drop). While a player
 * owner is on the stack, {@link CrafterEnchantBonus} raises the levels of that player's worn and
 * held gear. {@link #pushEnchantMaxRank}/{@link #popEnchantMaxRank} do the same for the enchanting
 * table roll, and {@link #pushEnchantMenu}/{@link #popEnchantMenu} name the menu whose
 * {@code slotsChanged} is running. All three are stacks so nested calls restore what they found.</p>
 */
public final class EnchantContext {

    /** Stands in for "no menu" on the menu stack: ArrayDeque rejects nulls. */
    private static final Object NO_OWNER = new Object();

    /** Gated: only a player with Enchant Bonus (or a mask over one) is ever pushed. See {@link OwnerStack}. */
    private static final OwnerStack OWNERS = new OwnerStack();
    private static final ThreadLocal<ArrayDeque<Integer>> ENCHANT_MAX_RANK = ThreadLocal.withInitial(ArrayDeque::new);
    private static final ThreadLocal<ArrayDeque<Integer>> ENCHANT_MAX_SHELVES = ThreadLocal.withInitial(ArrayDeque::new);
    private static final ThreadLocal<ArrayDeque<Object>> ENCHANT_MENU = ThreadLocal.withInitial(ArrayDeque::new);

    private EnchantContext() {}

    /** Mobs and players without Enchant Bonus skip the stack (one volatile read) unless a bracket is already open on this thread. */
    public static void pushOwner(Entity entity) {
        OWNERS.enter(entity, entity instanceof Player player && CrafterRank.enchantBonus(player) > 0);
    }

    /** Never re-reads the rank: pops only what this bracket pushed (see {@link OwnerStack}). */
    public static void popOwner() {
        OWNERS.exit();
    }

    /** The player the current enchantment read is for, or null. */
    public static Player owner() {
        return OWNERS.top() instanceof Player player ? player : null;
    }

    /**
     * The roller's Enchant Max rank for the table roll in progress (each enchantment's levels follow its
     * group) and the levels past the table's top its bookshelves allow ({@link EnchantTableReach#shelfLevels}).
     */
    public static void pushEnchantMaxRank(int rank, int shelfLevels) {
        ENCHANT_MAX_RANK.get().push(Math.max(0, rank));
        ENCHANT_MAX_SHELVES.get().push(Math.max(0, shelfLevels));
    }

    public static void popEnchantMaxRank() {
        ArrayDeque<Integer> ranks = ENCHANT_MAX_RANK.get();
        if (!ranks.isEmpty()) ranks.pop();
        ArrayDeque<Integer> shelves = ENCHANT_MAX_SHELVES.get();
        if (!shelves.isEmpty()) shelves.pop();
    }

    public static int enchantMaxRank() {
        Integer top = ENCHANT_MAX_RANK.get().peek();
        return top == null ? 0 : top;
    }

    /** Levels past the table's top the current roll's bookshelves allow; 0 outside a roll. */
    public static int enchantMaxShelfLevels() {
        Integer top = ENCHANT_MAX_SHELVES.get().peek();
        return top == null ? 0 : top;
    }

    public static void pushEnchantMenu(Object menu) {
        ENCHANT_MENU.get().push(menu == null ? NO_OWNER : menu);
    }

    public static void popEnchantMenu() {
        ArrayDeque<Object> stack = ENCHANT_MENU.get();
        if (!stack.isEmpty()) stack.pop();
    }

    /** The enchanting menu whose {@code slotsChanged} is running on this thread, or null. */
    public static Object enchantMenu() {
        Object top = ENCHANT_MENU.get().peek();
        return top == NO_OWNER ? null : top;
    }
}

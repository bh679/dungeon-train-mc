package games.brennan.dungeontrain.block.dungeonchest;

import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * The Dungeon Chest's sets: nine gear slots each, one page per set. Everyone has the first; the others are
 * bought in order with banked emeralds and kept for good.
 *
 * <p>Only the next set is ever shown, and only once the last one owned is full or the bank can pay for it.
 * Once shown it stays shown. Pure rules, no world.</p>
 */
public final class DungeonChestSets {

    /** What each set costs, the first one first. */
    private static final List<Long> PRICES = List.of(0L, 250L, 1_000L, 15_000L, 150_000L);

    public static final int MAX = PRICES.size();

    private DungeonChestSets() {}

    /** What set {@code set} (0-based) costs. */
    public static long price(int set) {
        return PRICES.get(set);
    }

    /** How many sets a player who owns {@code owned} sees, having seen {@code shown} before. */
    public static int shown(int owned, int shown, List<ItemStack> items, long emeralds) {
        if (owned >= MAX || shown > owned) return Math.max(owned, Math.min(shown, Math.min(MAX, owned + 1)));
        return isFull(owned - 1, items) || emeralds >= price(owned) ? owned + 1 : owned;
    }

    /** Whether the next set can be bought: it is shown and the bank covers it. */
    public static boolean canBuy(int owned, int shown, long emeralds) {
        return owned < MAX && shown > owned && emeralds >= price(owned);
    }

    /** Whether every gear slot of set {@code set} holds something. */
    static boolean isFull(int set, List<ItemStack> items) {
        for (int column = 0; column < DungeonChestSlots.SET_SIZE; column++) {
            if (items.get(DungeonChestSlots.index(set, column)).isEmpty()) return false;
        }
        return true;
    }

    /** A saved count of sets, brought into range: at least the first, at most all. */
    public static int clamp(int sets) {
        return Math.max(1, Math.min(MAX, sets));
    }
}

package games.brennan.dungeontrain.block.dungeonchest;

import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntUnaryOperator;

/**
 * What a change to the chest's slots costs: an item taken before its level is charged for, and whatever goes in
 * is free for the rest of that life, something paid for included. So a payment is not returned, or putting an item
 * back would make it free for nothing. Pure: the menu hands in the slots as they were and as they are, so every
 * way of taking an item (click, shift, number key, drop) is charged by this one rule.
 *
 * @param lives      the life each slot's item was put in during, blank for an unknown one
 * @param bankChange what the change adds to the bank, negative for a charge
 */
public record DungeonChestTolls(List<String> lives, long bankChange) {

    public DungeonChestTolls {
        lives = List.copyOf(lives);
    }

    public static DungeonChestTolls opened(List<String> lives) {
        return new DungeonChestTolls(lives, 0);
    }

    /**
     * The tolls once the slots went from {@code before} to {@code after} during {@code life}.
     *
     * @param price what the item a slot held in {@code before} cost to take, 0 when free
     */
    public DungeonChestTolls settle(List<ItemStack> before, List<ItemStack> after, IntUnaryOperator price, String life) {
        List<String> nextLives = new ArrayList<>(lives);
        long change = 0;
        for (int i = 0; i < before.size(); i++) {
            ItemStack was = before.get(i), now = after.get(i);
            int cost = isTaken(was, now) ? Math.max(0, price.applyAsInt(i)) : 0;
            change -= cost;
            if (!isSame(was, now)) nextLives.set(i, now.isEmpty() ? "" : life);
            // Part of a stack pays for all of it, so what is left is free this life.
            else if (cost > 0) nextLives.set(i, life);
        }
        return new DungeonChestTolls(nextLives, change);
    }

    private static boolean isTaken(ItemStack was, ItemStack now) {
        return !was.isEmpty() && (!isSame(was, now) || now.getCount() < was.getCount());
    }

    private static boolean isSame(ItemStack a, ItemStack b) {
        return a.isEmpty() ? b.isEmpty() : ItemStack.isSameItemSameComponents(a, b);
    }
}

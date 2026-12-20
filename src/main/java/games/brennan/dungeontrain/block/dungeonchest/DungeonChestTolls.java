package games.brennan.dungeontrain.block.dungeonchest;

import games.brennan.dungeontrain.provenance.ItemProvenance;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntUnaryOperator;

/**
 * What a change to the chest's slots costs: an item taken before its level is charged for, one put back
 * before the chest is closed is refunded. Pure: the menu hands in the slots as they were and as they are,
 * so every way of taking an item (click, shift, number key, drop) is charged by this one rule.
 *
 * @param lives      the life each slot's item was put in during, blank for an unknown one
 * @param paid       what was paid for since the chest was opened and is not back in it
 * @param bankChange what the change adds to the bank, negative for a charge
 */
public record DungeonChestTolls(List<String> lives, List<Paid> paid, long bankChange) {

    /** An item taken early, as it left, the life it was put in during and what it cost. */
    public record Paid(ItemStack stack, String life, int price) {}

    public DungeonChestTolls {
        lives = List.copyOf(lives);
        paid = List.copyOf(paid);
    }

    public static DungeonChestTolls opened(List<String> lives) {
        return new DungeonChestTolls(lives, List.of(), 0);
    }

    /**
     * The tolls once the slots went from {@code before} to {@code after} during {@code life}.
     *
     * @param price what the item a slot held in {@code before} cost to take, 0 when free
     */
    public DungeonChestTolls settle(List<ItemStack> before, List<ItemStack> after, IntUnaryOperator price, String life) {
        List<String> nextLives = new ArrayList<>(lives);
        List<Paid> nextPaid = new ArrayList<>(paid);
        long change = 0;
        for (int i = 0; i < before.size(); i++) {
            ItemStack was = before.get(i), now = after.get(i);
            if (!isTaken(was, now) || price.applyAsInt(i) <= 0) continue;
            change -= price.applyAsInt(i);
            // Part of a stack pays for all of it, so what is left is free this life and has nothing to refund.
            if (isSame(was, now)) nextLives.set(i, life);
            else nextPaid.add(new Paid(was.copy(), lives.get(i), price.applyAsInt(i)));
        }
        for (int i = 0; i < before.size(); i++) {
            ItemStack now = after.get(i);
            if (isSame(before.get(i), now)) continue;
            int back = now.isEmpty() ? -1 : indexOf(nextPaid, now);
            if (back >= 0) {
                Paid refund = nextPaid.remove(back);
                change += refund.price();
                nextLives.set(i, refund.life());
            } else {
                nextLives.set(i, now.isEmpty() ? "" : life);
            }
        }
        return new DungeonChestTolls(nextLives, nextPaid, change);
    }

    private static boolean isTaken(ItemStack was, ItemStack now) {
        return !was.isEmpty() && (!isSame(was, now) || now.getCount() < was.getCount());
    }

    private static boolean isSame(ItemStack a, ItemStack b) {
        return a.isEmpty() ? b.isEmpty() : ItemStack.isSameItemSameComponents(a, b);
    }

    /**
     * The payment {@code stack} is the item of. Its history doesn't count, as it is written in when the item is
     * first held, but its level does: a lookalike from an earlier level is worth less and gets nothing back.
     */
    private static int indexOf(List<Paid> paid, ItemStack stack) {
        ItemStack plain = ItemProvenance.withoutRecord(stack);
        for (int i = 0; i < paid.size(); i++) {
            ItemStack left = paid.get(i).stack();
            if (DungeonChestLevels.of(left) == DungeonChestLevels.of(stack)
                && ItemStack.matches(ItemProvenance.withoutRecord(left), plain)) return i;
        }
        return -1;
    }
}

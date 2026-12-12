package games.brennan.dungeontrain.block.dungeonchest;

import games.brennan.dungeontrain.provenance.HackedItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * The Dungeon Chest's emerald slot: a count with no limit, not a stack. Emeralds go in whole (dropped on
 * the slot or shift-clicked from the inventory) and come out as plain emeralds: one at a time onto the
 * cursor, a stack into the inventory, or as many stacks as fit.
 *
 * <p>Pure functions over copies; each returns a fresh {@link Result} and changes nothing it was given.
 * Nothing is made or lost: emeralds in the bank plus emeralds held is the same before and after.</p>
 */
public final class DungeonChestEmeralds {

    /** A stack of emeralds. */
    public static final int STACK = 64;

    /** The bank, the cursor and the main inventory after a move. */
    public record Result(long bank, ItemStack carried, List<ItemStack> main) {}

    private DungeonChestEmeralds() {}

    /**
     * Whether {@code stack} can be banked: emeralds, but not hacked ones, whose flag would be lost in the
     * count and come back out clean.
     */
    public static boolean banks(ItemStack stack) {
        return stack.is(Items.EMERALD) && !HackedItem.isHacked(stack);
    }

    /** Banks {@code stack} whole when it {@link #banks}; returns the new bank and what is left of it. */
    public static Result deposit(long bank, ItemStack stack, List<ItemStack> main) {
        if (!banks(stack)) return new Result(bank, stack.copy(), copy(main));
        return new Result(bank + stack.getCount(), ItemStack.EMPTY, copy(main));
    }

    /** One emerald onto the cursor: an empty cursor, or plain emeralds with room for one more. */
    public static Result takeOne(long bank, ItemStack carried, List<ItemStack> main) {
        if (bank <= 0) return new Result(bank, carried.copy(), copy(main));
        if (carried.isEmpty()) return new Result(bank - 1, new ItemStack(Items.EMERALD), copy(main));
        boolean plain = ItemStack.isSameItemSameComponents(carried, new ItemStack(Items.EMERALD));
        if (!plain || carried.getCount() >= carried.getMaxStackSize()) {
            return new Result(bank, carried.copy(), copy(main));
        }
        return new Result(bank - 1, carried.copyWithCount(carried.getCount() + 1), copy(main));
    }

    /** Up to {@code stacks} stacks into the inventory, as far as there is room; the rest stays banked. */
    public static Result takeStacks(long bank, int stacks, ItemStack carried, List<ItemStack> main) {
        List<ItemStack> m = copy(main);
        long left = bank;
        for (int i = 0; i < stacks && left > 0; i++) {
            int want = (int) Math.min(STACK, left);
            int placed = want - insert(m, new ItemStack(Items.EMERALD, want)).getCount();
            left -= placed;
            if (placed < want) break;
        }
        return new Result(left, carried.copy(), m);
    }

    /** As many stacks into the inventory as fit. */
    public static Result takeAll(long bank, ItemStack carried, List<ItemStack> main) {
        return takeStacks(bank, main.size(), carried, main);
    }

    private static List<ItemStack> copy(List<ItemStack> stacks) {
        List<ItemStack> out = new ArrayList<>(stacks.size());
        for (ItemStack stack : stacks) out.add(stack.copy());
        return out;
    }

    /** Puts {@code stack} into {@code main}, stacking first; returns what didn't fit. */
    private static ItemStack insert(List<ItemStack> main, ItemStack stack) {
        int left = stack.getCount();
        for (int j = 0; j < main.size() && left > 0; j++) {
            ItemStack in = main.get(j);
            if (in.isEmpty() || !ItemStack.isSameItemSameComponents(in, stack)) continue;
            int room = in.getMaxStackSize() - in.getCount();
            if (room <= 0) continue;
            int moved = Math.min(room, left);
            main.set(j, in.copyWithCount(in.getCount() + moved));
            left -= moved;
        }
        for (int j = 0; j < main.size() && left > 0; j++) {
            if (!main.get(j).isEmpty()) continue;
            int moved = Math.min(stack.getMaxStackSize(), left);
            main.set(j, stack.copyWithCount(moved));
            left -= moved;
        }
        return left <= 0 ? ItemStack.EMPTY : stack.copyWithCount(left);
    }
}

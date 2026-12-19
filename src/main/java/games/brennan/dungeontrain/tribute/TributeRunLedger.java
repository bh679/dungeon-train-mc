package games.brennan.dungeontrain.tribute;

import net.minecraft.world.Container;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * The sums behind taking things back out of an open Tribute Chest during a run: what was put in this run
 * ({@link TributeRunDeposits}), what the chest held when it was opened, and what it holds now. An item may
 * leave only as far as this run's own count of it; what was there before never does. Pure: changes nothing
 * it is given.
 */
final class TributeRunLedger {

    private final List<TributeRunDeposits.Entry> before;
    private final List<ItemStack> opened;

    /** @param before what this run had put in when the chest was opened; {@code opened} what it held then. */
    TributeRunLedger(List<TributeRunDeposits.Entry> before, List<ItemStack> opened) {
        this.before = List.copyOf(before);
        this.opened = copy(opened);
    }

    /**
     * How many of {@code item} may still leave a chest holding {@code now}. A vault may have paid some of
     * this run's items out since they went in, so the count is never more than the chest held on opening.
     */
    int allowance(ItemStack item, List<ItemStack> now) {
        if (item.isEmpty()) return 0;
        int held = total(now, item);
        int had = total(opened, item);
        return Math.clamp((long) Math.min(recorded(item), had) + held - had, 0, held);
    }

    /** What this run has in a chest holding {@code now}, to keep on the player. */
    List<TributeRunDeposits.Entry> entries(List<ItemStack> now) {
        List<TributeRunDeposits.Entry> out = new ArrayList<>();
        for (ItemStack item : distinct(now)) {
            int count = allowance(item, now);
            if (count > 0) out.add(new TributeRunDeposits.Entry(item.copyWithCount(1), count));
        }
        return List.copyOf(out);
    }

    private int recorded(ItemStack item) {
        int sum = 0;
        for (TributeRunDeposits.Entry entry : before) {
            if (ItemStack.isSameItemSameComponents(entry.item(), item)) sum += entry.count();
        }
        return sum;
    }

    /**
     * Whether a click on a chest slot may go ahead. Plain takes may: the slot itself gives no more than the
     * allowance. A click that would move the slot's stack whole may only when all of it is this run's.
     *
     * @param inSlot    what the slot holds
     * @param other     what would go in: the stack on the cursor, or for a number key the one in that slot
     * @param allowance how many of {@code inSlot} may leave
     */
    static boolean allows(ClickType click, ItemStack inSlot, ItemStack other, int allowance) {
        boolean whole = inSlot.isEmpty() || allowance >= inSlot.getCount();
        return switch (click) {
            case QUICK_CRAFT -> true; // a drag only ever places
            case QUICK_MOVE, THROW -> allowance > 0;
            case SWAP -> whole;
            case PICKUP -> {
                if (whole) yield true;
                if (other.isEmpty()) yield allowance > 0;
                // Adding to the stack. A full one takes nothing more, but a bundle would still take the item inside it.
                yield ItemStack.isSameItemSameComponents(inSlot, other)
                    && inSlot.getCount() < inSlot.getMaxStackSize();
            }
            case PICKUP_ALL, CLONE -> false;
        };
    }

    // ---- stored against now ----

    /** Whether {@code now} holds less of anything than {@code stored}. */
    static boolean tookAny(List<ItemStack> stored, List<ItemStack> now) {
        return distinct(stored).stream().anyMatch(item -> taken(item, stored, now) > 0);
    }

    /** How many of {@code item} left between {@code stored} and {@code now}. */
    static int taken(ItemStack item, List<ItemStack> stored, List<ItemStack> now) {
        return Math.max(0, total(stored, item) - total(now, item));
    }

    /** {@code stored} without what {@code now} no longer holds, and without anything new. */
    static List<ItemStack> withoutTaken(List<ItemStack> stored, List<ItemStack> now) {
        List<ItemStack> out = copy(stored);
        for (ItemStack item : distinct(stored)) {
            int left = taken(item, stored, now);
            for (int i = 0; i < out.size() && left > 0; i++) {
                ItemStack there = out.get(i);
                if (!ItemStack.isSameItemSameComponents(there, item)) continue;
                int gone = Math.min(left, there.getCount());
                out.set(i, gone == there.getCount() ? ItemStack.EMPTY : there.copyWithCount(there.getCount() - gone));
                left -= gone;
            }
        }
        return out;
    }

    static List<ItemStack> contents(Container chest) {
        List<ItemStack> out = new ArrayList<>(chest.getContainerSize());
        for (int slot = 0; slot < chest.getContainerSize(); slot++) out.add(chest.getItem(slot).copy());
        return out;
    }

    private static int total(List<ItemStack> stacks, ItemStack item) {
        int sum = 0;
        for (ItemStack stack : stacks) {
            if (!stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, item)) sum += stack.getCount();
        }
        return sum;
    }

    private static List<ItemStack> distinct(List<ItemStack> stacks) {
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack stack : stacks) {
            if (stack.isEmpty()) continue;
            if (out.stream().noneMatch(seen -> ItemStack.isSameItemSameComponents(seen, stack))) out.add(stack);
        }
        return out;
    }

    private static List<ItemStack> copy(List<ItemStack> stacks) {
        List<ItemStack> out = new ArrayList<>(stacks.size());
        for (ItemStack stack : stacks) out.add(stack.copy());
        return out;
    }
}

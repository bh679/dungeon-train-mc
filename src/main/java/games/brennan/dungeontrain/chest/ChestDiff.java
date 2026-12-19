package games.brennan.dungeontrain.chest;

import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Comparing two Ender Chest contents, by item and by slot. Pure. */
public final class ChestDiff {

    private ChestDiff() {}

    /** One slot's stack. */
    public record Placed(int slot, ItemStack stack) {}

    /**
     * A chest whose screen was open, put right.
     *
     * @param chest    what it should hold now
     * @param stripped what was in it that nobody put there
     * @param restored what had gone with that, and is back
     */
    public record Repair(List<ItemStack> chest, List<Placed> stripped, List<Placed> restored) {
        public boolean isClean() {
            return stripped.isEmpty();
        }
    }

    /**
     * Judge {@code live} against {@code copy}, its contents a moment ago, while its screen is open. What is new
     * must have come from {@code before}, everything the player had to hand then. Counted by item, not by slot,
     * so sorting and stacking pass. Taking things out is always fine, unless something else was slipped in: then
     * what went missing without reaching the player's hands ({@code after}) goes back too.
     */
    public static Repair repairOpen(List<ItemStack> copy, List<ItemStack> live, List<ItemStack> before, List<ItemStack> after) {
        List<ItemStack> hadInChest = copies(copy);
        List<ItemStack> hadToHand = copies(before);
        // Every stack claims its own slot, then the rest of the chest, and only then what was to hand: so what is
        // missing at the end is missing from the slot it was in.
        int[] accounted = new int[live.size()];
        for (int i = 0; i < live.size() && i < hadInChest.size(); i++) {
            accounted[i] = take(hadInChest.subList(i, i + 1), live.get(i));
        }
        for (List<ItemStack> from : List.of(hadInChest, hadToHand)) {
            for (int i = 0; i < live.size(); i++) {
                accounted[i] += take(from, live.get(i).copyWithCount(live.get(i).getCount() - accounted[i]));
            }
        }
        List<ItemStack> chest = new ArrayList<>(live.size());
        List<Placed> stripped = new ArrayList<>();
        for (int i = 0; i < live.size(); i++) {
            ItemStack stack = live.get(i);
            int extra = stack.getCount() - accounted[i];
            if (extra > 0) stripped.add(new Placed(i, stack.copyWithCount(extra)));
            chest.add(accounted[i] > 0 ? stack.copyWithCount(accounted[i]) : ItemStack.EMPTY);
        }
        if (stripped.isEmpty()) return new Repair(chest, List.of(), List.of());
        return new Repair(chest, List.copyOf(stripped), putBack(chest, hadInChest, arrived(before, after)));
    }

    /** Put each of {@code missing} (by slot) that did not arrive with the player back into {@code chest}. */
    private static List<Placed> putBack(List<ItemStack> chest, List<ItemStack> missing, List<ItemStack> arrived) {
        List<Placed> restored = new ArrayList<>();
        for (int i = 0; i < missing.size() && i < chest.size(); i++) {
            ItemStack gone = missing.get(i);
            int lost = gone.getCount() - take(arrived, gone);
            if (gone.isEmpty() || lost <= 0) continue;
            restored.addAll(place(chest, i, gone, lost));
        }
        return List.copyOf(restored);
    }

    /** Put {@code count} of {@code stack} into {@code slot} as far as it fits, then wherever else there is room. No slot is overfilled. */
    private static List<Placed> place(List<ItemStack> chest, int slot, ItemStack stack, int count) {
        List<Placed> out = new ArrayList<>();
        int left = count;
        for (int i = -1; i < chest.size() && left > 0; i++) {
            int at = i < 0 ? slot : i;
            ItemStack there = chest.get(at);
            int n = there.isEmpty() ? Math.min(left, Math.max(stack.getMaxStackSize(), stack.getCount()))
                    : ItemStack.isSameItemSameComponents(there, stack) ? Math.min(left, stack.getMaxStackSize() - there.getCount()) : 0;
            if (n <= 0) continue;
            chest.set(at, stack.copyWithCount(there.getCount() + n));
            out.add(new Placed(at, stack.copyWithCount(n)));
            left -= n;
        }
        return out;
    }

    /** What {@code after} holds that {@code before} did not. */
    private static List<ItemStack> arrived(List<ItemStack> before, List<ItemStack> after) {
        List<ItemStack> left = copies(before);
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack stack : after) {
            int had = take(left, stack);
            if (had < stack.getCount()) out.add(stack.copyWithCount(stack.getCount() - had));
        }
        return out;
    }

    /** The slots of {@code of} that differ from {@code other}, with what {@code of} holds there. */
    public static List<Placed> differing(List<ItemStack> of, List<ItemStack> other) {
        List<Placed> out = new ArrayList<>();
        for (int i = 0; i < of.size(); i++) {
            ItemStack stack = of.get(i);
            if (!stack.isEmpty() && (i >= other.size() || !ItemStack.matches(stack, other.get(i)))) {
                out.add(new Placed(i, stack.copy()));
            }
        }
        return List.copyOf(out);
    }

    public static List<ItemStack> copies(List<ItemStack> stacks) {
        List<ItemStack> out = new ArrayList<>(stacks.size());
        for (ItemStack stack : stacks) out.add(stack.copy());
        return out;
    }

    /** Take as many of {@code stack} as {@code from} has, up to its count; answers how many that was. Shrinks {@code from}. */
    public static int take(List<ItemStack> from, ItemStack stack) {
        int taken = 0;
        for (ItemStack other : from) {
            if (stack.isEmpty() || taken == stack.getCount()) break;
            if (!ItemStack.isSameItemSameComponents(stack, other)) continue;
            int n = Math.min(stack.getCount() - taken, other.getCount());
            other.shrink(n);
            taken += n;
        }
        return taken;
    }
}

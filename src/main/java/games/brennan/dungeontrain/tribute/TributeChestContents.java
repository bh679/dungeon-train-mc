package games.brennan.dungeontrain.tribute;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A Tribute Chest's stored tag as live stacks: {@link TributeChestStore#SIZE} slots, parsed against the
 * running registries. An entry that does not parse (an item from a mod since removed) is kept as its raw
 * tag and written back untouched, in its own slot while that slot stays empty, else in the first free one.
 */
public final class TributeChestContents {

    private final ItemStack[] stacks = new ItemStack[TributeChestStore.SIZE];
    private final Map<Integer, CompoundTag> unparsed = new HashMap<>();

    private TributeChestContents() {
        java.util.Arrays.fill(stacks, ItemStack.EMPTY);
    }

    public static TributeChestContents parse(ListTag items, HolderLookup.Provider registries) {
        TributeChestContents out = new TributeChestContents();
        for (int i = 0; i < items.size(); i++) {
            CompoundTag entry = items.getCompound(i);
            int slot = entry.getInt(TributeChestStore.TAG_SLOT);
            if (slot < 0 || slot >= TributeChestStore.SIZE) continue;
            ItemStack stack = ItemStack.parse(registries, entry).orElse(ItemStack.EMPTY);
            if (stack.isEmpty()) out.unparsed.put(slot, entry.copy());
            else out.stacks[slot] = stack;
        }
        return out;
    }

    public ItemStack get(int slot) {
        return stacks[slot];
    }

    public void set(int slot, ItemStack stack) {
        stacks[slot] = stack == null ? ItemStack.EMPTY : stack;
    }

    /**
     * Puts {@code adding} in, stacking first, then in free slots (one keeping an item the game can't read is
     * not free). Returns copies of what did not fit.
     */
    public List<ItemStack> addAll(List<ItemStack> adding) {
        List<ItemStack> rest = new ArrayList<>();
        for (ItemStack stack : adding) {
            ItemStack left = stack.copy();
            for (int slot = 0; slot < stacks.length && !left.isEmpty(); slot++) {
                ItemStack there = stacks[slot];
                if (there.isEmpty() || !ItemStack.isSameItemSameComponents(there, left)) continue;
                int moved = Math.min(left.getCount(), there.getMaxStackSize() - there.getCount());
                if (moved <= 0) continue;
                stacks[slot] = there.copyWithCount(there.getCount() + moved);
                left.shrink(moved);
            }
            for (int slot = 0; slot < stacks.length && !left.isEmpty(); slot++) {
                if (!stacks[slot].isEmpty() || unparsed.containsKey(slot)) continue;
                stacks[slot] = left.copy();
                left = ItemStack.EMPTY;
            }
            if (!left.isEmpty()) rest.add(left);
        }
        return rest;
    }

    /** Whether no slot holds a live stack (raw entries the game can't read don't count). */
    public boolean isEmptyOfStacks() {
        for (ItemStack stack : stacks) {
            if (!stack.isEmpty()) return false;
        }
        return true;
    }

    public ListTag toTag(HolderLookup.Provider registries) {
        ListTag out = new ListTag();
        boolean[] used = new boolean[TributeChestStore.SIZE];
        for (int slot = 0; slot < stacks.length; slot++) {
            if (stacks[slot].isEmpty()) continue;
            CompoundTag entry = (CompoundTag) stacks[slot].save(registries, new CompoundTag());
            entry.putInt(TributeChestStore.TAG_SLOT, slot);
            out.add(entry);
            used[slot] = true;
        }
        List<CompoundTag> homeless = new ArrayList<>();
        unparsed.forEach((slot, raw) -> {
            if (!used[slot]) {
                used[slot] = true;
                out.add(withSlot(raw, slot));
            } else {
                homeless.add(raw);
            }
        });
        for (CompoundTag raw : homeless) {
            for (int slot = 0; slot < used.length; slot++) {
                if (used[slot]) continue;
                used[slot] = true;
                out.add(withSlot(raw, slot));
                break;
            }
        }
        return out;
    }

    private static Tag withSlot(CompoundTag raw, int slot) {
        CompoundTag copy = raw.copy();
        copy.putInt(TributeChestStore.TAG_SLOT, slot);
        return copy;
    }
}

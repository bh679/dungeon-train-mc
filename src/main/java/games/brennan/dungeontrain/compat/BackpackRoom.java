package games.brennan.dungeontrain.compat;

import games.brennan.ediblebackpacks.registry.ModAttachments;
import games.brennan.ediblebackpacks.storage.BackpackData;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.ItemStackHandler;

/**
 * Room in the player's unlocked Edible Backpacks slots, for items that don't fit the inventory (a Riding
 * Trader delivery). Only unlocked slots count; a closed panel still counts. The backpack's handler takes
 * any item. Edible Backpacks is jarJar'd into every DT jar, so it is always loaded. Server thread.
 */
public final class BackpackRoom {

    private BackpackRoom() {}

    /** Empty unlocked backpack slots. */
    public static int freeSlots(Player player) {
        BackpackData backpack = player.getData(ModAttachments.BACKPACK);
        ItemStackHandler items = backpack.items();
        int usable = Math.min(backpack.unlocked(), items.getSlots());
        int free = 0;
        for (int slot = 0; slot < usable; slot++) {
            if (items.getStackInSlot(slot).isEmpty()) free++;
        }
        return free;
    }

    /**
     * Put {@code stack} in the unlocked backpack slots: topping up matching stacks first, then empty slots.
     * Returns what didn't fit (empty when it all went in). {@code stack} itself is left untouched.
     */
    public static ItemStack insert(Player player, ItemStack stack) {
        if (stack.isEmpty()) return ItemStack.EMPTY;
        BackpackData backpack = player.getData(ModAttachments.BACKPACK);
        ItemStackHandler items = backpack.items();
        int usable = Math.min(backpack.unlocked(), items.getSlots());
        ItemStack left = stack.copy();
        for (int slot = 0; slot < usable && !left.isEmpty(); slot++) {
            ItemStack in = items.getStackInSlot(slot);
            if (!in.isEmpty() && ItemStack.isSameItemSameComponents(in, left)) left = items.insertItem(slot, left, false);
        }
        for (int slot = 0; slot < usable && !left.isEmpty(); slot++) {
            if (items.getStackInSlot(slot).isEmpty()) left = items.insertItem(slot, left, false);
        }
        return left;
    }
}

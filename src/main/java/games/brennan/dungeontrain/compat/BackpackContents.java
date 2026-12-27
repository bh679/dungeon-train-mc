package games.brennan.dungeontrain.compat;

import games.brennan.ediblebackpacks.registry.ModAttachments;
import games.brennan.ediblebackpacks.storage.BackpackData;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * What sits in the player's unlocked Edible Backpacks slots. The slots ride the player's
 * {@code InventoryMenu}, so the client sees the same contents the server holds. Edible Backpacks is
 * jarJar'd into every DT jar, so it is always loaded.
 */
public final class BackpackContents {

    /** Where a player file keeps the backpack. */
    private static final String KEY = "ediblebackpacks:backpack";

    private BackpackContents() {}

    /** Copies of every non-empty stack in the unlocked backpack slots, in slot order. */
    public static List<ItemStack> stacks(Player player) {
        BackpackData backpack = player.getData(ModAttachments.BACKPACK);
        ItemStackHandler items = backpack.items();
        int usable = Math.min(backpack.unlocked(), items.getSlots());
        List<ItemStack> out = new ArrayList<>();
        for (int slot = 0; slot < usable; slot++) {
            ItemStack stack = items.getStackInSlot(slot);
            if (!stack.isEmpty()) out.add(stack.copy());
        }
        return List.copyOf(out);
    }

    /** {@link #stacks} from a player file that isn't loaded. Locked slots can't hold anything. */
    public static List<ItemStack> savedStacks(CompoundTag playerTag, HolderLookup.Provider registries) {
        CompoundTag saved = playerTag.getCompound("neoforge:attachments").getCompound(KEY);
        ItemStackHandler items = new ItemStackHandler();
        items.deserializeNBT(registries, saved.getCompound("items"));
        List<ItemStack> out = new ArrayList<>();
        for (int slot = 0; slot < items.getSlots(); slot++) {
            if (!items.getStackInSlot(slot).isEmpty()) out.add(items.getStackInSlot(slot));
        }
        return List.copyOf(out);
    }

    /**
     * Run {@code edit} on the live stack in every filled backpack slot, locked ones included. It may change the
     * stack in place and returns whether it did; a changed stack is written back (one emptied leaves the slot
     * empty). The backpack saves whole with the player, and its slots ride every open menu, which sends the
     * change to the client. True when any stack changed.
     */
    public static boolean edit(Player player, Predicate<ItemStack> edit) {
        return edit(player.getData(ModAttachments.BACKPACK).items(), edit);
    }

    /** {@link #edit(Player, Predicate)} over the slots themselves. */
    static boolean edit(IItemHandlerModifiable items, Predicate<ItemStack> edit) {
        boolean changed = false;
        for (int slot = 0; slot < items.getSlots(); slot++) {
            ItemStack stack = items.getStackInSlot(slot);
            if (stack.isEmpty() || !edit.test(stack)) continue;
            items.setStackInSlot(slot, stack.isEmpty() ? ItemStack.EMPTY : stack);
            changed = true;
        }
        return changed;
    }

    /** Empty every backpack slot, locked ones included. */
    public static void clear(Player player) {
        ItemStackHandler items = player.getData(ModAttachments.BACKPACK).items();
        for (int slot = 0; slot < items.getSlots(); slot++) items.setStackInSlot(slot, ItemStack.EMPTY);
    }

    /** Every backpack slot, locked ones included, as a tag for {@link #load}. */
    public static CompoundTag save(Player player, HolderLookup.Provider registries) {
        return player.getData(ModAttachments.BACKPACK).items().serializeNBT(registries);
    }

    /** Put {@link #save}'s slots back, replacing what is there. Unlocked slots are left as they are. */
    public static void load(Player player, CompoundTag tag, HolderLookup.Provider registries) {
        ItemStackHandler items = player.getData(ModAttachments.BACKPACK).items();
        ItemStackHandler saved = new ItemStackHandler(items.getSlots());
        saved.deserializeNBT(registries, tag);
        for (int slot = 0; slot < items.getSlots(); slot++) {
            items.setStackInSlot(slot, slot < saved.getSlots() ? saved.getStackInSlot(slot) : ItemStack.EMPTY);
        }
    }
}

package games.brennan.dungeontrain.tribute;

import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.wrapper.InvWrapper;

import java.util.function.Function;
import java.util.function.Supplier;

/**
 * A death visitor's Ender Chest as a hopper sees it ({@link TributeHopperCapabilities}): items only come
 * out. Nothing goes in, so a hopper or dropper pointed at it can't fill it.
 */
final class EnderChestHopperOutput extends InvWrapper {

    /** Runs what takes an item out, as a change of ours ({@code ChestWrites}). */
    private final Function<Supplier<ItemStack>, ItemStack> write;

    EnderChestHopperOutput(Container enderChest, Function<Supplier<ItemStack>, ItemStack> write) {
        super(enderChest);
        this.write = write;
    }

    @Override
    public ItemStack extractItem(int slot, int amount, boolean simulate) {
        if (simulate) return super.extractItem(slot, amount, true);
        return write.apply(() -> super.extractItem(slot, amount, false));
    }

    @Override
    public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
        return stack;
    }

    @Override
    public boolean isItemValid(int slot, ItemStack stack) {
        return false;
    }
}

package games.brennan.dungeontrain.tribute;

import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.wrapper.InvWrapper;

/**
 * A death visitor's Ender Chest as a hopper sees it ({@link TributeHopperCapabilities}): items only come
 * out. Nothing goes in, so a hopper or dropper pointed at it can't fill it.
 */
final class EnderChestHopperOutput extends InvWrapper {

    EnderChestHopperOutput(Container enderChest) {
        super(enderChest);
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

package games.brennan.dungeontrain.tribute;

import games.brennan.dungeonperks.perks.item.CosmicAppleHoldings;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * A death visitor's Tribute Chest as a hopper sees it ({@link TributeHopperCapabilities}): items only go in.
 * In every chest mode, because what a hopper brings is the visitor's own Ender Chest, never a copy.
 *
 * <p>When the visitor has the chest open it fills the open copy ({@link TributeChestMenu#openOn}), which then
 * stores itself, so the menu's own next save can't overwrite what came in. Otherwise it works on the stored
 * chest, read once per hopper transfer (NeoForge asks for a fresh handler each time) and stored after
 * each item that goes in.</p>
 */
final class TributeChestHopperInput implements IItemHandler {

    private final ServerPlayer owner;
    private final String key;
    private TributeChestContents stored;

    TributeChestHopperInput(ServerPlayer owner, String key) {
        this.owner = owner;
        this.key = key;
    }

    @Override
    public int getSlots() {
        return TributeChestStore.SIZE;
    }

    @Override
    public ItemStack getStackInSlot(int slot) {
        TributeChestMenu open = TributeChestMenu.openOn(owner.getUUID(), key);
        return open != null ? open.chest().getItem(slot) : stored().get(slot);
    }

    @Override
    public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
        if (stack.isEmpty() || slot < 0 || slot >= TributeChestStore.SIZE || !isItemValid(slot, stack)) return stack;
        // The chest's file can't be read right now: taking it for empty would store this item over the rest.
        if (!readable()) return stack;
        ItemStack inSlot = getStackInSlot(slot);
        int room = room(inSlot, stack);
        if (room <= 0) return stack;
        int moved = Math.min(room, stack.getCount());
        if (!simulate) put(slot, inSlot.isEmpty() ? stack.copyWithCount(moved) : inSlot.copyWithCount(inSlot.getCount() + moved));
        return moved == stack.getCount() ? ItemStack.EMPTY : stack.copyWithCount(stack.getCount() - moved);
    }

    /** How many of {@code stack} fit on top of {@code inSlot}. */
    static int room(ItemStack inSlot, ItemStack stack) {
        if (inSlot.isEmpty()) return stack.getMaxStackSize();
        if (!ItemStack.isSameItemSameComponents(inSlot, stack)) return 0;
        return inSlot.getMaxStackSize() - inSlot.getCount();
    }

    private void put(int slot, ItemStack stack) {
        TributeChestMenu open = TributeChestMenu.openOn(owner.getUUID(), key);
        if (open != null) {
            Container chest = open.chest();
            chest.setItem(slot, stack);
            open.storeNow();
            return;
        }
        TributeChestContents contents = stored();
        contents.set(slot, stack);
        TributeChests.save(owner.getUUID(), key, contents, owner.registryAccess());
    }

    @Override
    public ItemStack extractItem(int slot, int amount, boolean simulate) {
        return ItemStack.EMPTY;
    }

    @Override
    public int getSlotLimit(int slot) {
        return Item.DEFAULT_MAX_STACK_SIZE;
    }

    @Override
    public boolean isItemValid(int slot, ItemStack stack) {
        // A Cosmic Apple never keeps in a tribute room, nor in a box or bundle on its way in.
        return !CosmicAppleHoldings.holdsApple(stack);
    }

    private TributeChestContents stored() {
        if (stored == null) stored = TributeChests.tryLoad(owner.getUUID(), key, owner.registryAccess());
        // Only to look at: insertItem refuses while the chest can't be read, and this is not remembered.
        return stored != null ? stored : TributeChestContents.parse(new net.minecraft.nbt.ListTag(), owner.registryAccess());
    }

    private boolean readable() {
        return TributeChestMenu.openOn(owner.getUUID(), key) != null || stored != null
            || TributeChests.tryLoad(owner.getUUID(), key, owner.registryAccess()) != null;
    }
}

package games.brennan.dungeontrain.tribute;

import games.brennan.dungeonperks.perks.item.CosmicAppleHoldings;
import games.brennan.dungeontrain.portal.tribute.TributeVisitCheckpoints;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.function.Predicate;

/**
 * A death visitor's Tribute Chest as a hopper sees it ({@link TributeHopperCapabilities}): items only go in.
 * In every chest mode, because what a hopper brings is the visitor's own Ender Chest, never a copy.
 *
 * <p>When the visitor has the chest open it fills the open copy ({@link TributeChestMenu#openOn}), so the
 * menu's own next save can't overwrite what came in. Otherwise it works on the stored chest, read once per
 * hopper transfer (NeoForge asks for a fresh handler each time).</p>
 *
 * <p>Either way the chest is only held ({@link TributeChests#hold}), not written for each item: its file is
 * written just before the Ender Chest or the visit's record is. Until then a crash finds every item where the
 * last save had it.</p>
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
        // The chest is read and nothing has moved: a visit's record that could not read it earlier knows it now.
        if (!simulate) TributeVisitCheckpoints.tributeChestRead(owner);
        ItemStack inSlot = getStackInSlot(slot);
        return insert(inSlot, stack, simulate, now -> put(slot, inSlot, now));
    }

    /**
     * What is left of {@code stack} after as much as fits goes on top of {@code inSlot}. {@code put} stores the
     * slot's new stack and answers whether the chest took it: when it did not, nothing was taken. Pure.
     */
    static ItemStack insert(ItemStack inSlot, ItemStack stack, boolean simulate, Predicate<ItemStack> put) {
        int room = room(inSlot, stack);
        if (room <= 0) return stack;
        int moved = Math.min(room, stack.getCount());
        ItemStack now = inSlot.isEmpty() ? stack.copyWithCount(moved) : inSlot.copyWithCount(inSlot.getCount() + moved);
        if (!simulate && !put.test(now)) return stack;
        return moved == stack.getCount() ? ItemStack.EMPTY : stack.copyWithCount(stack.getCount() - moved);
    }

    /** How many of {@code stack} fit on top of {@code inSlot}. */
    static int room(ItemStack inSlot, ItemStack stack) {
        if (inSlot.isEmpty()) return stack.getMaxStackSize();
        if (!ItemStack.isSameItemSameComponents(inSlot, stack)) return 0;
        return inSlot.getMaxStackSize() - inSlot.getCount();
    }

    /** False while the chest can't be written: the slot is as it was ({@code before}), in memory too. */
    private boolean put(int slot, ItemStack before, ItemStack stack) {
        TributeChestMenu open = TributeChestMenu.openOn(owner.getUUID(), key);
        if (open != null) {
            Container chest = open.chest();
            chest.setItem(slot, stack);
            if (open.holdNow()) return true;
            chest.setItem(slot, before);
            return false;
        }
        TributeChestContents contents = stored();
        contents.set(slot, stack);
        if (TributeChests.hold(owner.getUUID(), key, contents, owner.registryAccess())) return true;
        contents.set(slot, before);
        return false;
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

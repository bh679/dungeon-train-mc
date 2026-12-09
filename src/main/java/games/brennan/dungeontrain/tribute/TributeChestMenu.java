package games.brennan.dungeontrain.tribute;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;

/**
 * The Tribute Chest's screen: vanilla's 3-row chest ({@link MenuType#GENERIC_9x3}, so the client needs no
 * screen of its own) over the owner's stored chest, saved after every change.
 *
 * <p>{@link Mode} limits it on a death visit, server side: the client may draw a move for a moment before
 * the server puts it back. {@link Mode#DEPOSIT} only lets items in (what is taken out would be cleared when
 * the visit ends); {@link Mode#LOOK} lets nothing move (the drops it would copy are still out there).</p>
 */
public final class TributeChestMenu extends ChestMenu {

    /** What the owner may do with their chest here. */
    public enum Mode { FULL, DEPOSIT, LOOK }

    private final Mode mode;

    private TributeChestMenu(int id, Inventory inventory, Container chest, Mode mode) {
        super(MenuType.GENERIC_9x3, id, inventory, chest, 3);
        this.mode = mode;
    }

    /** The menu for {@code player}'s chest under {@code key}, saving to it as it changes. */
    public static TributeChestMenu open(int id, ServerPlayer player, String key, Mode mode) {
        TributeChestContents contents = TributeChests.load(player.getUUID(), key, player.registryAccess());
        SimpleContainer chest = new SimpleContainer(TributeChestStore.SIZE);
        for (int slot = 0; slot < TributeChestStore.SIZE; slot++) chest.setItem(slot, contents.get(slot).copy());
        chest.addListener(changed -> {
            for (int slot = 0; slot < TributeChestStore.SIZE; slot++) contents.set(slot, changed.getItem(slot).copy());
            TributeChests.save(player.getUUID(), key, contents, player.registryAccess());
        });
        return new TributeChestMenu(id, player.getInventory(), chest, mode);
    }

    private boolean isChestSlot(int slotId) {
        return slotId >= 0 && slotId < TributeChestStore.SIZE;
    }

    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        if (!allowed(slotId, button, clickType)) {
            sendAllDataToRemote();
            return;
        }
        super.clicked(slotId, button, clickType, player);
    }

    private boolean allowed(int slotId, int button, ClickType clickType) {
        if (mode == Mode.FULL) return true;
        // Collecting a stack onto the cursor pulls from the chest too.
        if (clickType == ClickType.PICKUP_ALL) return false;
        if (mode == Mode.LOOK) {
            return !isChestSlot(slotId) && clickType != ClickType.QUICK_MOVE && clickType != ClickType.QUICK_CRAFT;
        }
        // Deposit: into the chest from the inventory, never out of it.
        if (!isChestSlot(slotId)) return true;
        if (clickType == ClickType.QUICK_CRAFT) return true; // a drag only ever places
        if (clickType != ClickType.PICKUP) return false;
        ItemStack carried = getCarried();
        ItemStack inSlot = getSlot(slotId).getItem();
        if (carried.isEmpty()) return false;
        return inSlot.isEmpty() || ItemStack.isSameItemSameComponents(carried, inSlot);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (mode == Mode.LOOK) return ItemStack.EMPTY;
        if (mode == Mode.DEPOSIT && isChestSlot(index)) return ItemStack.EMPTY;
        return super.quickMoveStack(player, index);
    }
}

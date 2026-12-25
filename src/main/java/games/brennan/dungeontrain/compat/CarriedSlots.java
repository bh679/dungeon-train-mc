package games.brennan.dungeontrain.compat;

import games.brennan.ediblebackpacks.menu.BackpackLayout;
import games.brennan.ediblebackpacks.registry.ModAttachments;
import games.brennan.ediblebackpacks.storage.BackpackData;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * One numbering for every slot a player carries items in, for the item pickers and the packets they send:
 * 0 to 40 are the vanilla inventory's own indices (hotbar, grid, armour, offhand), then come the Edible
 * Backpacks slots in the order they unlock. The backpack rides the player's {@code InventoryMenu}, so client
 * and server read the same items; it counts whether or not its panels are open.
 */
public final class CarriedSlots {

    /** Vanilla inventory slots: 36 + armour + offhand. */
    public static final int INVENTORY = 41;
    /** Every slot, locked backpack ones included. */
    public static final int COUNT = INVENTORY + BackpackLayout.MAX_SLOTS;

    private CarriedSlots() {}

    /** The number of backpack slot {@code index} (0-based, in unlock order). */
    public static int ofBackpack(int index) {
        return INVENTORY + index;
    }

    /** Backpack slots the player has unlocked. */
    public static int unlocked(Player player) {
        return clampUnlocked(player.getData(ModAttachments.BACKPACK).unlocked());
    }

    static int clampUnlocked(int unlocked) {
        return Math.max(0, Math.min(unlocked, BackpackLayout.MAX_SLOTS));
    }

    /** True for an inventory slot, or a backpack slot within the first {@code unlocked}. Pure. */
    static boolean usable(int slot, int unlocked) {
        return slot >= 0 && slot < INVENTORY + clampUnlocked(unlocked);
    }

    /** The live stack in {@code slot}; empty for a locked or unknown slot. */
    public static ItemStack stack(Player player, int slot) {
        if (slot >= 0 && slot < INVENTORY) return player.getInventory().getItem(slot);
        if (slot < 0 || slot >= COUNT) return ItemStack.EMPTY;
        BackpackData backpack = player.getData(ModAttachments.BACKPACK);
        return usable(slot, backpack.unlocked()) ? backpack.items().getStackInSlot(slot - INVENTORY) : ItemStack.EMPTY;
    }
}

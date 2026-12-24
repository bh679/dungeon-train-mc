package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.item.LiveEyeId;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.function.Predicate;

/**
 * Finds the Live Eye a player is wearing, or has just taken off, wherever the click put it: still on the
 * head, on the cursor, or in the inventory, crafting grid or Edible Backpack, inside a bundle in any of
 * them included. {@link LiveFeedEvents} burns it or turns it into a TV through {@link #replace}, so a new
 * way off the head only has to be added here. One thrown out of the inventory never lands:
 * {@link LiveFeedEvents#onToss} takes it first, with {@link #takeFrom}.
 */
final class WornLiveEye {

    private WornLiveEye() {}

    /** A Live Eye that has been on a head: it was given its stream id there ({@link LiveEyeId}). */
    static boolean hasBeenWorn(ItemStack stack) {
        return LiveEyeHoldings.isRealEye(stack) && !LiveEyeId.get(stack).isEmpty();
    }

    /** Put {@code with} (empty = nothing) in the place of {@code player}'s worn Live Eye. False when they have none. */
    static boolean replace(ServerPlayer player, ItemStack with) {
        if (LiveEyeHoldings.isRealEye(player.getItemBySlot(EquipmentSlot.HEAD))) {
            player.setItemSlot(EquipmentSlot.HEAD, with);
            return true;
        }
        // The one that was worn first; one that never streamed only when there is no such eye.
        return replace(player, WornLiveEye::hasBeenWorn, with) || replace(player, LiveEyeHoldings::isRealEye, with);
    }

    /** {@code tossed} without the worn Live Eye in it: empty when it is the eye, the same stack when it holds none. */
    static ItemStack takeFrom(ItemStack tossed) {
        return LiveEyeHoldings.replaceFirst(tossed, WornLiveEye::hasBeenWorn, ItemStack.EMPTY);
    }

    private static boolean replace(ServerPlayer player, Predicate<ItemStack> which, ItemStack with) {
        ItemStack carried = player.containerMenu.getCarried();
        ItemStack left = LiveEyeHoldings.replaceFirst(carried, which, with);
        if (left != carried) {
            player.containerMenu.setCarried(left);
            return true;
        }
        if (replaceIn(player.getInventory(), which, with)) return true;
        if (replaceIn(player.inventoryMenu.getCraftSlots(), which, with)) return true;
        ItemStackHandler backpack = LiveEyeLootResolver.backpack(player);
        for (int i = 0; i < backpack.getSlots(); i++) {
            ItemStack stack = backpack.getStackInSlot(i);
            ItemStack next = LiveEyeHoldings.replaceFirst(stack, which, with);
            if (next == stack) continue;
            backpack.setStackInSlot(i, next);
            return true;
        }
        return false;
    }

    private static boolean replaceIn(Container container, Predicate<ItemStack> which, ItemStack with) {
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack stack = container.getItem(i);
            ItemStack next = LiveEyeHoldings.replaceFirst(stack, which, with);
            if (next == stack) continue;
            container.setItem(i, next);
            return true;
        }
        return false;
    }
}

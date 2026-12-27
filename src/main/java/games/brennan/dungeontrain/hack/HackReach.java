package games.brennan.dungeontrain.hack;

import games.brennan.dungeontrain.chest.ChestWrites;
import games.brennan.dungeontrain.compat.BackpackContents;
import games.brennan.ediblebackpacks.menu.BackpackSlot;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.function.Predicate;

/**
 * Every stack a player can reach right now: their inventory, Edible Backpacks slots, cursor, ender chest and the
 * menu they have open.
 * Shared by Brennan's verdicts that act on an item in game ({@link HackKeepMarks}, {@link HackRemovals}).
 */
final class HackReach {

    /** Works on one stack in place (and whatever it holds). Returns how many items it changed. */
    @FunctionalInterface
    interface Action {
        int apply(ItemStack stack);
    }

    /** How many items changed, and whether any of them were in the ender chest. */
    record Changed(int total, boolean enderChest) {}

    private HackReach() {}

    /**
     * Whether {@code test} holds for any stack {@code player} can reach now. Only looks: {@code test} must not change
     * the stack, and the ender chest is not opened for writing, so this is the cheap question to ask every second
     * before {@link #forEach}. Server thread.
     */
    static boolean any(ServerPlayer player, Predicate<ItemStack> test) {
        boolean[] found = {false};
        all(player, stack -> {
            if (!found[0]) found[0] = test.test(stack);
            return 0;
        });
        return found[0];
    }

    /** Run {@code action} on everything {@code player} can reach now. Server thread. */
    static Changed forEach(ServerPlayer player, Action action) {
        return ChestWrites.write(player, "verdict", () -> all(player, action));
    }

    private static Changed all(ServerPlayer player, Action action) {
        int ender = in(player.getEnderChestInventory(), action);
        int n = ender + in(player.getInventory(), action);
        int[] backpack = {0};
        BackpackContents.edit(player, stack -> {
            int changed = on(stack, action);
            backpack[0] += changed;
            return changed > 0;
        });
        n += backpack[0];
        ItemStack carried = player.containerMenu.getCarried();
        int cursor = on(carried, action);
        if (cursor > 0) player.containerMenu.setCarried(carried.isEmpty() ? ItemStack.EMPTY : carried);
        n += cursor;
        if (player.containerMenu != player.inventoryMenu) {
            for (Slot slot : player.containerMenu.slots) {
                // A result slot only previews what the menu would make; it is nobody's item yet.
                // The backpack's slots ride every menu, and were done above.
                if (slot.container == player.getInventory() || slot.container == player.getEnderChestInventory()
                    || slot.container instanceof ResultContainer || slot instanceof BackpackSlot) continue;
                ItemStack stack = slot.getItem();
                int changed = on(stack, action);
                if (changed > 0) {
                    slot.set(stack.isEmpty() ? ItemStack.EMPTY : stack);
                    n += changed;
                }
            }
        }
        return new Changed(n, ender > 0);
    }

    private static int in(Container container, Action action) {
        int n = 0;
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack stack = container.getItem(i);
            int changed = on(stack, action);
            if (changed > 0) {
                container.setItem(i, stack.isEmpty() ? ItemStack.EMPTY : stack);
                container.setChanged();
                n += changed;
            }
        }
        return n;
    }

    private static int on(ItemStack stack, Action action) {
        return stack == null || stack.isEmpty() ? 0 : action.apply(stack);
    }
}

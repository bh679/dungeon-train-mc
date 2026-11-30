package games.brennan.dungeontrain.market;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** Inventory helpers for the market. Server thread. */
public final class MarketGive {

    private MarketGive() {}

    /** Put {@code stack} in the inventory, dropping what doesn't fit at the player's feet. */
    public static void give(ServerPlayer player, ItemStack stack) {
        if (stack.isEmpty()) return;
        if (!player.getInventory().add(stack) && !stack.isEmpty()) {
            player.drop(stack, false);
        }
    }

    /** Empty main-inventory slots: how many lots can be delivered without dropping any. */
    public static int freeSlots(ServerPlayer player) {
        int free = 0;
        for (ItemStack s : player.getInventory().items) {
            if (s.isEmpty()) free++;
        }
        return free;
    }

    /** Emeralds the player carries in the main inventory. */
    public static int emeralds(ServerPlayer player) {
        int n = 0;
        for (ItemStack s : player.getInventory().items) {
            if (s.is(net.minecraft.world.item.Items.EMERALD)) n += s.getCount();
        }
        return n;
    }

    /** Take {@code count} emeralds from the main inventory; false (and nothing taken) if short. */
    public static boolean takeEmeralds(ServerPlayer player, int count) {
        if (emeralds(player) < count) return false;
        int left = count;
        for (ItemStack s : player.getInventory().items) {
            if (left == 0) break;
            if (!s.is(net.minecraft.world.item.Items.EMERALD)) continue;
            int n = Math.min(left, s.getCount());
            s.shrink(n);
            left -= n;
        }
        player.getInventory().setChanged();
        return true;
    }
}

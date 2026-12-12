package games.brennan.dungeontrain.market;

import games.brennan.dungeontrain.compat.BackpackRoom;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/** Inventory helpers for the market. Server thread. */
public final class MarketGive {

    private MarketGive() {}

    /**
     * Put {@code stack} in the inventory, then what doesn't fit in the unlocked backpack slots, dropping
     * only what still doesn't fit at the player's feet.
     */
    public static void give(ServerPlayer player, ItemStack stack) {
        if (stack.isEmpty()) return;
        ItemStack left = intoInventory(player.getInventory(), stack);
        if (!left.isEmpty()) left = BackpackRoom.insert(player, left);
        if (!left.isEmpty()) player.drop(left, false);
    }

    /**
     * Put {@code stack} in the main inventory: topping up matching stacks, then empty slots. Returns what
     * didn't fit. Not {@code Inventory.add}: in creative that deletes whatever doesn't fit and answers
     * true, so nothing would reach the backpack. {@code stack} itself is left untouched.
     */
    private static ItemStack intoInventory(Inventory inventory, ItemStack stack) {
        ItemStack left = stack.copy();
        for (ItemStack in : inventory.items) {
            if (left.isEmpty()) break;
            if (in.isEmpty() || !ItemStack.isSameItemSameComponents(in, left)) continue;
            int n = Math.min(inventory.getMaxStackSize(in) - in.getCount(), left.getCount());
            if (n <= 0) continue;
            in.grow(n);
            left.shrink(n);
        }
        for (int slot = 0; slot < inventory.items.size() && !left.isEmpty(); slot++) {
            if (!inventory.items.get(slot).isEmpty()) continue;
            inventory.items.set(slot, left.split(inventory.getMaxStackSize(left)));
        }
        inventory.setChanged();
        return left;
    }

    /**
     * Empty main-inventory slots plus empty unlocked backpack slots: how many lots can be delivered
     * without dropping any.
     */
    public static int freeSlots(ServerPlayer player) {
        int free = 0;
        for (ItemStack s : player.getInventory().items) {
            if (s.isEmpty()) free++;
        }
        return free + BackpackRoom.freeSlots(player);
    }

    /** Emeralds the player carries in the main inventory. */
    public static int emeralds(ServerPlayer player) {
        int n = 0;
        for (ItemStack s : player.getInventory().items) {
            if (s.is(net.minecraft.world.item.Items.EMERALD)) n += s.getCount();
        }
        return n;
    }

    /** Emeralds the player's plain emeralds and emerald blocks are worth, main inventory. */
    public static long emeraldValue(ServerPlayer player) {
        return games.brennan.dungeontrain.trader.consign.EmeraldPrice.valueOf(player.getInventory().items);
    }

    /**
     * Take {@code price} worth of plain emeralds and emerald blocks from the main inventory, breaking a
     * block for change when the loose ones run short ({@link games.brennan.dungeontrain.trader.consign.EmeraldPrice#plan}).
     * False, and nothing taken, when the inventory can't cover it.
     */
    public static boolean takeEmeraldValue(ServerPlayer player, int price) {
        int blocks = 0;
        int loose = 0;
        for (ItemStack s : player.getInventory().items) {
            if (!games.brennan.dungeontrain.trader.consign.EmeraldPrice.isPlain(s)) continue;
            if (s.is(net.minecraft.world.item.Items.EMERALD_BLOCK)) blocks += s.getCount();
            else loose += s.getCount();
        }
        var take = games.brennan.dungeontrain.trader.consign.EmeraldPrice.plan(blocks, loose, price);
        if (take == null) return false;
        shrinkPlain(player, net.minecraft.world.item.Items.EMERALD_BLOCK, take.blocks());
        shrinkPlain(player, net.minecraft.world.item.Items.EMERALD, take.loose());
        player.getInventory().setChanged();
        if (take.change() > 0) give(player, new ItemStack(net.minecraft.world.item.Items.EMERALD, take.change()));
        return true;
    }

    private static void shrinkPlain(ServerPlayer player, net.minecraft.world.item.Item item, int count) {
        int left = count;
        for (ItemStack s : player.getInventory().items) {
            if (left == 0) break;
            if (!s.is(item) || !games.brennan.dungeontrain.trader.consign.EmeraldPrice.isPlain(s)) continue;
            int n = Math.min(left, s.getCount());
            s.shrink(n);
            left -= n;
        }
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

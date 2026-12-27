package games.brennan.dungeontrain.tribute;

import games.brennan.dungeontrain.player.DungeonChestStore;
import games.brennan.dungeontrain.portal.tribute.TributeRoomKeys;
import net.minecraft.core.HolderLookup;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;

/**
 * What leaving the tribute room puts at stake, in sixteenths of an emerald: the items about to be lost
 * against what the player keeps for their next life, the Dungeon Chest (its emeralds included) and the
 * Tribute Chest of the profile they are on. Priced by {@link TributeChests#unitValue}, so a full shulker
 * box counts what is in it.
 */
public record TributeStakes(long lost, long kept) {

    /** Reads {@code player}'s two chests. Server thread only, as their stores are. */
    public static TributeStakes of(ServerPlayer player, List<ItemStack> losing) {
        HolderLookup.Provider registries = player.registryAccess();
        DungeonChestStore.Chest dungeon = DungeonChestStore.DEFAULT.load(
            player.getUUID(), DungeonChestStore.profileKey(player), registries);
        TributeChestContents tribute = TributeChests.load(
            player.getUUID(), TributeRoomKeys.keyFor(player.getServer().overworld(), player), registries);
        long kept = value(dungeon.items()) + value(dungeon.spill())
            + dungeon.emeralds() * TributeChests.unitValue(new ItemStack(Items.EMERALD));
        for (TributeVaultPayout.Slot slot : TributeChests.slots(tribute)) kept += slot.count() * slot.unitValue();
        return new TributeStakes(value(losing), kept);
    }

    private static long value(List<ItemStack> stacks) {
        long sum = 0;
        for (ItemStack stack : stacks) {
            if (!stack.isEmpty()) sum += stack.getCount() * TributeChests.unitValue(stack);
        }
        return sum;
    }
}

package games.brennan.dungeontrain.tribute.stash;

import games.brennan.dungeontrain.compat.TradeEverythingBridge;
import games.brennan.dungeontrain.player.LoseAllOnDeath;
import games.brennan.dungeontrain.portal.tribute.TributeRoomKeys;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions;
import games.brennan.dungeontrain.tribute.TributeChestContents;
import games.brennan.dungeontrain.tribute.TributeChestMenu;
import games.brennan.dungeontrain.tribute.TributeChests;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/**
 * Where a player leaving has things the Dungeon Chest could keep: on them, in their Ender Chest, in their
 * Tribute Chest, and in the other chests standing in their tribute room. Server thread only.
 *
 * @param items   every slot holding something the Dungeon Chest has a slot for
 * @param tribute the player's Tribute Chest, kept open so a hopper and this never overwrite each other; null
 *                when it isn't one they may take from. Whoever holds this closes it ({@link #close}).
 */
record StashSources(List<Item> items, @Nullable TributeChestMenu tribute) {

    /** The chests, in the order the screen lists them. */
    enum Source { ON_YOU, ENDER_CHEST, TRIBUTE_CHEST, OTHER_CHESTS }

    /** One slot: where it is, and the container and index it stands for. */
    record Item(Source source, Container container, int index) {
        ItemStack stack() {
            return container.getItem(index);
        }
    }

    static StashSources find(ServerPlayer player) {
        TributeRoomVisitSessions.Session visit = TributeRoomVisitSessions.get(player.getUUID());
        List<Item> out = new ArrayList<>();
        // Dead, what they carried is already on the ground of a world about to go.
        if (player.isAlive()) add(out, Source.ON_YOU, player.getInventory());
        add(out, Source.ENDER_CHEST, player.getEnderChestInventory());
        String key = TributeRoomKeys.keyFor(player.getServer().overworld(), player);
        // A Tribute Chest whose file can't be read right now is left out: shown empty, it would be stored empty.
        TributeChestContents kept = mayEmptyTribute(player, visit)
            ? TributeChests.tryLoad(player.getUUID(), key, player.registryAccess()) : null;
        TributeChestMenu tribute = kept != null
            ? TributeChestMenu.open(0, player, key, TributeChestMenu.Mode.FULL, BlockPos.ZERO, kept)
            : null;
        if (tribute != null) add(out, Source.TRIBUTE_CHEST, tribute.chest());
        if (visit != null) {
            for (Container chest : standingIn(player.getServer().overworld(), visit.room())) {
                add(out, Source.OTHER_CHESTS, chest);
            }
        }
        return new StashSources(List.copyOf(out), tribute);
    }

    /**
     * The Tribute Chest gives things back where death takes everything. A visit that handed back a copy of the
     * drops only lets things in ({@code TributeChestAccess}).
     */
    private static boolean mayEmptyTribute(ServerPlayer player, @Nullable TributeRoomVisitSessions.Session visit) {
        return visit != null ? !visit.kitGiven() : LoseAllOnDeath.applies(player);
    }

    private static void add(List<Item> out, Source source, Container container) {
        for (int i = 0; i < container.getContainerSize(); i++) {
            if (StashOffer.isStashable(container.getItem(i))) out.add(new Item(source, container, i));
        }
    }

    /** The chests, barrels and shulker boxes in {@code room}. One whose loot was never rolled stays unopened. */
    private static List<Container> standingIn(ServerLevel level, BoundingBox room) {
        List<Container> out = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(room.minX(), room.minY(), room.minZ(), room.maxX(), room.maxY(), room.maxZ())) {
            BlockEntity be = level.getBlockEntity(pos);
            boolean chest = be instanceof ChestBlockEntity || be instanceof BarrelBlockEntity || be instanceof ShulkerBoxBlockEntity;
            if (chest && be instanceof RandomizableContainerBlockEntity container && container.getLootTable() == null) out.add(container);
        }
        return out;
    }

    List<ItemStack> stacks() {
        return items.stream().map(Item::stack).toList();
    }

    /** This with only the items there is {@code room} to show: what the chest lacks first, then the dearest. */
    StashSources shownIn(StashOffer.Room room, List<ItemStack> kept) {
        List<ItemStack> stacks = stacks();
        Comparator<Integer> wanted = Comparator
            .comparing((Integer i) -> !StashOffer.isLooseChange(stacks.get(i), kept))
            .thenComparing(Comparator.comparingLong((Integer i) -> worth(stacks.get(i))).reversed());
        List<Integer> order = IntStream.range(0, items.size()).boxed().sorted(wanted).toList();
        List<Integer> groups = items.stream().map(i -> i.source().ordinal()).toList();
        return new StashSources(StashOffer.fitting(groups, order, room).stream().map(items::get).toList(), tribute);
    }

    private static long worth(ItemStack stack) {
        return (long) TradeEverythingBridge.valueSixteenths(stack) * stack.getCount();
    }

    void close(ServerPlayer player) {
        if (tribute != null) tribute.removed(player);
    }
}

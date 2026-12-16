package games.brennan.dungeontrain.player;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.EnderChestLockBridge;
import games.brennan.dungeontrain.market.MarketSave;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions;
import games.brennan.dungeontrain.world.OwnerSave;
import games.brennan.enderchestpersistence.EnderChestStore;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Puts a singleplayer owner's Ender Chest and inventory on disk as one step. EnderChestPersistence keeps the
 * chest outside the world the inventory is saved in, and writes it whenever the player is saved, leaves, or
 * changes chests; this runs just ahead of each.
 *
 * <p>The order is the Dungeon Chest's: what left the chest leaves its file, then the inventory is saved, then
 * the chest is written whole (by EnderChestPersistence itself). On a tribute visit the visit's record already
 * covers both, so this stands aside. Runs after {@code ReopenedEnderChest}, which decides what the chest may
 * hold. Server thread only.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class EnderChestCommit {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The slot each player's live chest stands for. The verdict that picks it can change before the chest does. */
    private static final Map<UUID, String> SLOTS = new HashMap<>();

    private EnderChestCommit() {}

    // ---- what the chest's owner calls --------------------------------------------------------------

    /** {@code player}'s live chest is now the one for the slot they should have. */
    public static void settled(ServerPlayer player) {
        SLOTS.put(player.getUUID(), EnderChestLockBridge.effectiveSlotKey(player));
    }

    /** The live chest may be about to be swapped, which writes it: save the player first if it will be. */
    public static void beforeSwap(ServerPlayer player) {
        beforeSwap(player, EnderChestLockBridge.effectiveSlotKey(player));
    }

    private static void beforeSwap(ServerPlayer player, String next) {
        String slot = SLOTS.get(player.getUUID());
        if (slot != null && !slot.equals(next) && changed(player)) MarketSave.now(player);
    }

    // ---- events ------------------------------------------------------------------------------------

    /** The player's file was just written, EnderChestPersistence (NORMAL) is about to write the chest. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onSave(PlayerEvent.SaveToFile event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        List<ItemStack> stored = watched(player) ? stored(player) : null;
        if (stored == null) return;
        Container chest = player.getEnderChestInventory();
        List<ItemStack> live = stacks(chest);
        if (ItemStack.listMatches(stored, live)) return;
        List<ItemStack> kept = kept(stored, live);
        if (count(kept) < count(stored)) writeAs(chest, kept, () -> EnderChestStore.checkpoint(player));
        if (!OwnerSave.write(player)) {
            LOGGER.warn("[DungeonTrain] Ender Chest: {}'s inventory didn't reach level.dat first", player.getGameProfile().getName());
        }
    }

    /** EnderChestPersistence writes the chest as the player leaves, before the game saves them. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && changed(player)) MarketSave.now(player);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void afterLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SLOTS.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onGameMode(PlayerEvent.PlayerChangeGameModeEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            beforeSwap(player, EnderChestLockBridge.slotKey(player, event.getNewGameMode()));
        }
    }

    /** After EnderChestPersistence (LOW) swapped in the new game mode's chest. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void afterGameMode(PlayerEvent.PlayerChangeGameModeEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && SLOTS.containsKey(player.getUUID())) {
            SLOTS.put(player.getUUID(), EnderChestLockBridge.slotKey(player, event.getNewGameMode()));
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        SLOTS.clear();
    }

    // ---- reading -----------------------------------------------------------------------------------

    private static boolean watched(ServerPlayer player) {
        return SLOTS.containsKey(player.getUUID()) && EnderChestLockBridge.isActive() && OwnerSave.isOwner(player)
            && !TributeRoomVisitSessions.isVisiting(player.getUUID());
    }

    /** Whether the live chest holds anything its file does not, or the other way round. */
    private static boolean changed(ServerPlayer player) {
        List<ItemStack> stored = watched(player) ? stored(player) : null;
        return stored != null && !ItemStack.listMatches(stored, stacks(player.getEnderChestInventory()));
    }

    private static List<ItemStack> stacks(Container chest) {
        List<ItemStack> out = new ArrayList<>(chest.getContainerSize());
        for (int i = 0; i < chest.getContainerSize(); i++) out.add(chest.getItem(i));
        return out;
    }

    /** The chest's file as it stands, for the slot the live chest is; null when it does not read. */
    private static List<ItemStack> stored(ServerPlayer player) {
        Path file = EnderChestStore.file(player.getUUID());
        int size = player.getEnderChestInventory().getContainerSize();
        try {
            CompoundTag root = Files.isRegularFile(file)
                ? NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()) : new CompoundTag();
            return parse(root.getList(SLOTS.get(player.getUUID()), Tag.TAG_COMPOUND), size, player.registryAccess());
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Couldn't read the Ender Chest file {}: {}", file, e.toString());
            return null;
        }
    }

    // ---- pure --------------------------------------------------------------------------------------

    /** The {@code size} slots {@code items} describes, in the layout vanilla writes {@code EnderItems}. */
    static List<ItemStack> parse(ListTag items, int size, HolderLookup.Provider registries) {
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < size; i++) out.add(ItemStack.EMPTY);
        for (int i = 0; i < items.size(); i++) {
            CompoundTag entry = items.getCompound(i);
            int slot = entry.getByte("Slot") & 255;
            if (slot < size) out.set(slot, ItemStack.parse(registries, entry).orElse(ItemStack.EMPTY));
        }
        return out;
    }

    /**
     * {@code live} without anything {@code stored} does not also hold. Judged by item, not by slot, so a
     * sorted chest is kept whole.
     */
    static List<ItemStack> kept(List<ItemStack> stored, List<ItemStack> live) {
        List<ItemStack> left = new ArrayList<>();
        for (ItemStack stack : stored) left.add(stack.copy());
        List<ItemStack> out = new ArrayList<>(live.size());
        for (ItemStack stack : live) {
            int had = 0;
            for (ItemStack other : left) {
                if (stack.isEmpty() || had == stack.getCount()) break;
                if (!ItemStack.isSameItemSameComponents(stack, other)) continue;
                int n = Math.min(stack.getCount() - had, other.getCount());
                other.shrink(n);
                had += n;
            }
            out.add(had == 0 ? ItemStack.EMPTY : stack.copyWithCount(had));
        }
        return out;
    }

    static int count(List<ItemStack> stacks) {
        return stacks.stream().mapToInt(ItemStack::getCount).sum();
    }

    /** Run {@code write} with {@code chest} holding {@code contents}, then put the very same stacks back. */
    static void writeAs(Container chest, List<ItemStack> contents, Runnable write) {
        List<ItemStack> mine = stacks(chest);
        try {
            for (int i = 0; i < mine.size(); i++) chest.setItem(i, contents.get(i));
            write.run();
        } finally {
            for (int i = 0; i < mine.size(); i++) chest.setItem(i, mine.get(i));
        }
    }
}

package games.brennan.dungeontrain.player;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.EnderChestLockBridge;
import games.brennan.dungeontrain.market.MarketSave;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions;
import games.brennan.dungeontrain.world.OwnerSave;
import games.brennan.enderchestpersistence.BackpackContents;
import games.brennan.enderchestpersistence.EnderChestStore;
import games.brennan.enderchestpersistence.SophisticatedBackpacksBridge;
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

    /**
     * Run {@code swap}, which may put another chest in the live one's place and write both. If it will, the
     * player is saved first; and once more after, as that save said which chest they get next time while
     * still holding the last one's items.
     */
    public static void swap(ServerPlayer player, Runnable swap) {
        boolean saved = saveBeforeSwap(player, EnderChestLockBridge.effectiveSlotKey(player));
        swap.run();
        settled(player);
        if (saved) MarketSave.now(player);
    }

    private static boolean saveBeforeSwap(ServerPlayer player, String next) {
        String slot = SLOTS.get(player.getUUID());
        return slot != null && !slot.equals(next) && changed(player) && MarketSave.now(player);
    }

    /**
     * {@code player} has just joined on a Free Play chest that was never written, so what it shows came from
     * the world's own save: take out whatever their other chests hold, which is where it belongs.
     */
    public static void joined(ServerPlayer player) {
        String slot = EnderChestLockBridge.effectiveSlotKey(player);
        if (!EnderChestLockBridge.FREE_PLAY_SLOT.equals(slot) || !OwnerSave.isOwner(player)) return;
        CompoundTag root = file(player);
        if (root == null || root.contains(slot, Tag.TAG_LIST)) return;
        Container chest = player.getEnderChestInventory();
        List<ItemStack> live = stacks(chest), own = own(root, live, player.registryAccess());
        if (ItemStack.listMatches(live, own)) return;
        for (int i = 0; i < own.size(); i++) chest.setItem(i, own.get(i));
        LOGGER.info("[DungeonTrain] Ender Chest: {} item(s) {} joined with are in their other chests; left there",
            count(live) - count(own), player.getGameProfile().getName());
    }

    // ---- events ------------------------------------------------------------------------------------

    /** The player's file was just written, EnderChestPersistence (NORMAL) is about to write the chest. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onSave(PlayerEvent.SaveToFile event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Change change = change(player);
        if (change == null) return;
        Container chest = player.getEnderChestInventory();
        List<ItemStack> stored = change.stored, kept = kept(stored, change.steady);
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
            saveBeforeSwap(player, EnderChestLockBridge.slotKey(player, event.getNewGameMode()));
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

    /** What the chest's file holds, and the live chest without the backpacks whose contents the file has wrong. */
    private record Change(List<ItemStack> stored, List<ItemStack> steady) {}

    /** How the live chest differs from its file; null when it doesn't, or when there is nothing to do. */
    private static Change change(ServerPlayer player) {
        CompoundTag root = watched(player) ? file(player) : null;
        if (root == null) return null;
        String slot = SLOTS.get(player.getUUID());
        List<ItemStack> live = stacks(player.getEnderChestInventory());
        List<ItemStack> stored = parse(root.getList(slot, Tag.TAG_COMPOUND), live.size(), player.registryAccess());
        List<ItemStack> steady = steady(root, slot, live, player.registryAccess(), SophisticatedBackpacksBridge.get());
        return ItemStack.listMatches(stored, live) && ItemStack.listMatches(steady, live) ? null : new Change(stored, steady);
    }

    private static boolean changed(ServerPlayer player) {
        return change(player) != null;
    }

    private static List<ItemStack> stacks(Container chest) {
        List<ItemStack> out = new ArrayList<>(chest.getContainerSize());
        for (int i = 0; i < chest.getContainerSize(); i++) out.add(chest.getItem(i));
        return out;
    }

    /** {@code player}'s chest file as it stands, every slot; null when it does not read. */
    private static CompoundTag file(ServerPlayer player) {
        Path file = EnderChestStore.file(player.getUUID());
        try {
            return Files.isRegularFile(file) ? NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()) : new CompoundTag();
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
        List<ItemStack> left = copies(stored);
        List<ItemStack> out = new ArrayList<>(live.size());
        for (ItemStack stack : live) {
            int had = take(left, stack);
            out.add(had == 0 ? ItemStack.EMPTY : stack.copyWithCount(had));
        }
        return out;
    }

    /** {@code live} without anything a chest in {@code root} holds. */
    static List<ItemStack> own(CompoundTag root, List<ItemStack> live, HolderLookup.Provider registries) {
        List<ItemStack> others = new ArrayList<>();
        for (String slot : root.getAllKeys()) {
            if (root.contains(slot, Tag.TAG_LIST)) others.addAll(parse(root.getList(slot, Tag.TAG_COMPOUND), 256, registries));
        }
        List<ItemStack> out = new ArrayList<>(live.size());
        for (ItemStack stack : live) {
            int theirs = take(others, stack);
            out.add(theirs == 0 ? stack : stack.copyWithCount(stack.getCount() - theirs));
        }
        return out;
    }

    private static List<ItemStack> copies(List<ItemStack> stacks) {
        List<ItemStack> out = new ArrayList<>(stacks.size());
        for (ItemStack stack : stacks) out.add(stack.copy());
        return out;
    }

    /** Take as many of {@code stack} as {@code from} has, up to its count; answers how many that was. */
    private static int take(List<ItemStack> from, ItemStack stack) {
        int taken = 0;
        for (ItemStack other : from) {
            if (stack.isEmpty() || taken == stack.getCount()) break;
            if (!ItemStack.isSameItemSameComponents(stack, other)) continue;
            int n = Math.min(stack.getCount() - taken, other.getCount());
            other.shrink(n);
            taken += n;
        }
        return taken;
    }

    /**
     * {@code live} without any stack holding a Sophisticated backpack whose contents differ from what
     * {@code root} keeps for it. Such a backpack's stack is only an id, so it looks the same whatever is in it.
     */
    static List<ItemStack> steady(CompoundTag root, String slot, List<ItemStack> live, HolderLookup.Provider registries,
                                  BackpackContents.Storage world) {
        if (world == BackpackContents.NONE) return live;
        ListTag all = new ListTag();
        for (ItemStack stack : live) if (!stack.isEmpty()) all.add(stack.save(registries));
        CompoundTag now = root.copy();
        now.put(slot, all);
        // Drops what no chest refers to any more, so each answer below is about that stack alone.
        BackpackContents.capture(now, new ListTag(), world);
        List<ItemStack> out = new ArrayList<>(live.size());
        for (ItemStack stack : live) {
            ListTag one = new ListTag();
            if (!stack.isEmpty()) one.add(stack.save(registries));
            out.add(BackpackContents.capture(now.copy(), one, world) ? ItemStack.EMPTY : stack);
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

package games.brennan.dungeontrain.tribute;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.backup.PlayerBackupEvents;
import games.brennan.dungeontrain.compat.TradeEverythingBridge;
import games.brennan.dungeontrain.market.MarketWire;
import games.brennan.dungeontrain.portal.tribute.TributeRoomKeys;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The server's way into Tribute Chests: load and save one ({@link TributeChestStore}), size what a tribute
 * vault could pay a player ({@link TributeVaultPayout}), and pay it out. Every write goes through here so
 * the cheapest-item cache stays in step. Server thread only.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class TributeChests {

    /** Per {@code uuid|key}: the value of the chest's cheapest single item, or empty for an empty chest. */
    private static final Map<String, OptionalLong> CHEAPEST = new ConcurrentHashMap<>();

    private TributeChests() {}

    public static TributeChestContents load(UUID player, String key, HolderLookup.Provider registries) {
        return TributeChestContents.parse(TributeChestStore.DEFAULT.items(player, key), registries);
    }

    /** {@link #load} for opening the chest or adding to it: null when its file can't be read right now. */
    @Nullable
    public static TributeChestContents tryLoad(UUID player, String key, HolderLookup.Provider registries) {
        ListTag items = TributeChestStore.DEFAULT.tryItems(player, key);
        return items == null ? null : TributeChestContents.parse(items, registries);
    }

    /** Store {@code contents} as {@code player}'s chest under {@code key}. False if the write failed. */
    public static boolean save(UUID player, String key, TributeChestContents contents, HolderLookup.Provider registries) {
        boolean ok = TributeChestStore.DEFAULT.setItems(player, key, contents.toTag(registries));
        CHEAPEST.remove(cacheKey(player, key));
        if (ok) PlayerBackupEvents.keptChestChanged(player);
        return ok;
    }

    /**
     * {@code contents} is {@code player}'s chest from now on, written by the next {@link #flush}: for what a hopper
     * brings, item by item. False (nothing changed) while an earlier held chest can't be written.
     */
    static boolean hold(UUID player, String key, TributeChestContents contents, HolderLookup.Provider registries) {
        boolean ok = TributeChestStore.DEFAULT.hold(player, key, contents.toTag(registries));
        CHEAPEST.remove(cacheKey(player, key));
        if (ok) PlayerBackupEvents.keptChestChanged(player);
        return ok;
    }

    /**
     * Write what hoppers brought {@code player}'s chest since it was last written. Call it before anything the
     * items came from is saved: their Ender Chest, or the record of their visit. Costs nothing when nothing waits.
     */
    public static boolean flush(UUID player) {
        return TributeChestStore.DEFAULT.flush(player);
    }

    /** {@link #flush} as {@code player}'s visit ends: what can't be written now is kept to be stored later. */
    public static boolean flushOrOwe(UUID player) {
        return TributeChestStore.DEFAULT.flushOrOwe(player);
    }

    /**
     * {@link #save} failed and {@code player} is leaving their chest: keep {@code contents} to be stored the next
     * time the chest is read ({@link TributeChestStore#owe}). False when that could not be written either.
     */
    public static boolean owe(UUID player, String key, TributeChestContents contents, HolderLookup.Provider registries) {
        boolean ok = TributeChestStore.DEFAULT.owe(player, key, contents.toTag(registries));
        CHEAPEST.remove(cacheKey(player, key));
        return ok;
    }

    /** Whether a vault with {@code cap} has anything of {@code player}'s to pay. */
    public static boolean canPay(UUID player, String key, long cap, HolderLookup.Provider registries) {
        OptionalLong cheapest = CHEAPEST.get(cacheKey(player, key));
        if (cheapest == null) {
            TributeChestContents contents = tryLoad(player, key, registries);
            // Not remembered: a chest that could not be read is not an empty one.
            if (contents == null) return false;
            cheapest = cheapest(slots(contents));
            CHEAPEST.put(cacheKey(player, key), cheapest);
        }
        return cheapest.isPresent() && cheapest.getAsLong() <= cap;
    }

    /**
     * Whether a tribute vault {@code depth} carriages from spawn could pay anyone, a Trial Key counted: anyone
     * online, each from the chest their own run uses. The first carriages are built before anyone has joined,
     * so with nobody online every saved chest under the world's key counts.
     */
    public static boolean canPayAnyone(MinecraftServer server, int depth) {
        ServerLevel level = server.overworld();
        long cap = TributeVaultPayout.capSixteenths(depth, true);
        List<ServerPlayer> online = server.getPlayerList().getPlayers();
        if (!online.isEmpty()) {
            return online.stream().anyMatch(p ->
                canPay(p.getUUID(), TributeRoomKeys.keyFor(level, p), cap, level.registryAccess()));
        }
        String key = TributeRoomKeys.keyFor(level, null);
        return TributeChestStore.DEFAULT.players().stream()
            .anyMatch(uuid -> canPay(uuid, key, cap, level.registryAccess()));
    }

    /** What a Trial Key would do for {@code player}'s chest ({@link TributeVaultPayout#keyVerdict}). */
    public static TributeVaultPayout.KeyVerdict keyVerdict(UUID player, String key, long capWithout, long capWith,
                                                           HolderLookup.Provider registries) {
        return TributeVaultPayout.keyVerdict(slots(load(player, key, registries)), capWithout, capWith);
    }

    /**
     * Take {@code player}'s payout under {@code cap} out of their chest and return it; {@code plainCap} is the
     * cap without a key ({@link TributeVaultPayout#draw(List, long, long, long)}). Empty when nothing
     * fits, or when the chest could not be saved without it (nothing is paid that is still stored).
     */
    public static List<ItemStack> payOut(UUID player, String key, long cap, long plainCap, long seed,
                                         HolderLookup.Provider registries) {
        TributeChestContents contents = load(player, key, registries);
        List<TributeVaultPayout.Take> takes = TributeVaultPayout.draw(slots(contents), cap, plainCap, seed);
        if (takes.isEmpty()) return List.of();
        List<ItemStack> paid = new ArrayList<>();
        for (TributeVaultPayout.Take take : takes) {
            ItemStack stack = contents.get(take.slot());
            paid.add(stack.copyWithCount(take.count()));
            contents.set(take.slot(), stack.getCount() == take.count() ? ItemStack.EMPTY
                : stack.copyWithCount(stack.getCount() - take.count()));
        }
        return save(player, key, contents, registries) ? List.copyOf(paid) : List.of();
    }

    static List<TributeVaultPayout.Slot> slots(TributeChestContents contents) {
        List<TributeVaultPayout.Slot> out = new ArrayList<>();
        for (int slot = 0; slot < TributeChestStore.SIZE; slot++) {
            ItemStack stack = contents.get(slot);
            if (stack.isEmpty()) continue;
            out.add(new TributeVaultPayout.Slot(slot, stack.getCount(), unitValue(stack), kindOf(contents, slot)));
        }
        return out;
    }

    /** The first slot holding the same item as {@code slot}: what makes two stacks one kind of item. */
    private static int kindOf(TributeChestContents contents, int slot) {
        ItemStack stack = contents.get(slot);
        for (int first = 0; first < slot; first++) {
            if (ItemStack.isSameItemSameComponents(contents.get(first), stack)) return first;
        }
        return slot;
    }

    /** Nested containers deeper than this count as worth nothing more: vanilla can't nest them past it. */
    private static final int MAX_DEPTH = 8;

    /**
     * One item's trade value in sixteenths, counting what it holds: a full shulker box or bundle is worth
     * its contents too, so one cheap slot can't carry a chest's worth past the cap. An item with no value
     * counts as 1.
     */
    static long unitValue(ItemStack stack) {
        return unitValue(stack, 0);
    }

    private static long unitValue(ItemStack stack, int depth) {
        ItemStack one = stack.copyWithCount(1);
        List<ItemStack> held = depth < MAX_DEPTH ? MarketWire.contents(one) : List.of();
        if (!held.isEmpty()) {
            one.remove(DataComponents.CONTAINER);
            one.remove(DataComponents.BUNDLE_CONTENTS);
        }
        long value = Math.max(1, TradeEverythingBridge.valueSixteenths(one));
        for (ItemStack inner : held) value += inner.getCount() * unitValue(inner, depth + 1);
        return value;
    }

    private static OptionalLong cheapest(List<TributeVaultPayout.Slot> slots) {
        java.util.OptionalLong min = OptionalLong.empty();
        for (TributeVaultPayout.Slot s : slots) {
            if (s.count() > 0 && (min.isEmpty() || s.unitValue() < min.getAsLong())) min = OptionalLong.of(s.unitValue());
        }
        return min;
    }

    private static String cacheKey(UUID player, String key) {
        return player + "|" + key;
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        CHEAPEST.clear();
        TributeChestStore.DEFAULT.flushAll();
        TributeChestStore.DEFAULT.clearCache();
    }
}

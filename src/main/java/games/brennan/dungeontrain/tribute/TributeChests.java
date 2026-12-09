package games.brennan.dungeontrain.tribute;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.TradeEverythingBridge;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The server's way into Tribute Chests: load and save one ({@link TributeChestStore}), size what a tribute
 * vault could pay a player ({@link TributeVaultPayout}), and pay it out. Every write goes through here so
 * the cheapest-item cache and the world flag ({@link TributeWorldFlag}) stay in step. Server thread only.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class TributeChests {

    /** Per {@code uuid|key}: the value of the chest's cheapest single item, or empty for an empty chest. */
    private static final Map<String, OptionalLong> CHEAPEST = new ConcurrentHashMap<>();

    private TributeChests() {}

    public static TributeChestContents load(UUID player, String key, HolderLookup.Provider registries) {
        return TributeChestContents.parse(TributeChestStore.DEFAULT.items(player, key), registries);
    }

    /** Store {@code contents} as {@code player}'s chest under {@code key}. False if the write failed. */
    public static boolean save(UUID player, String key, TributeChestContents contents, HolderLookup.Provider registries) {
        boolean ok = TributeChestStore.DEFAULT.setItems(player, key, contents.toTag(registries));
        CHEAPEST.remove(cacheKey(player, key));
        if (ok && !contents.isEmptyOfStacks()) TributeWorldFlag.latch(key);
        return ok;
    }

    /** Whether a vault with {@code cap} has anything of {@code player}'s to pay. */
    public static boolean canPay(UUID player, String key, long cap, HolderLookup.Provider registries) {
        OptionalLong cheapest = CHEAPEST.computeIfAbsent(cacheKey(player, key),
            k -> cheapest(slots(load(player, key, registries))));
        return cheapest.isPresent() && cheapest.getAsLong() <= cap;
    }

    /**
     * Take {@code player}'s payout under {@code cap} out of their chest and return it. Empty when nothing
     * fits, or when the chest could not be saved without it (nothing is paid that is still stored).
     */
    public static List<ItemStack> payOut(UUID player, String key, long cap, long seed, HolderLookup.Provider registries) {
        TributeChestContents contents = load(player, key, registries);
        List<TributeVaultPayout.Take> takes = TributeVaultPayout.draw(slots(contents), cap, seed);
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
            out.add(new TributeVaultPayout.Slot(slot, stack.getCount(), unitValue(stack)));
        }
        return out;
    }

    /** One item's trade value in sixteenths; an item with none counts as 1. */
    private static long unitValue(ItemStack stack) {
        int value = TradeEverythingBridge.valueSixteenths(stack.copyWithCount(1));
        return Math.max(1, value);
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
        TributeChestStore.DEFAULT.clearCache();
        TributeWorldFlag.clear();
    }
}

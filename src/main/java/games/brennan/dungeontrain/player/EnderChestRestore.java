package games.brennan.dungeontrain.player;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.cheat.ReopenedEnderChest;
import games.brennan.dungeontrain.compat.EnderChestLockBridge;
import games.brennan.dungeontrain.net.relay.InventoryRestoreClient.EnderChest;
import games.brennan.dungeontrain.net.relay.InventoryRestoreClient.Stack;
import games.brennan.enderchestpersistence.EnderChestStore;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.TagParser;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;
import java.util.function.Predicate;

/**
 * The Ender Chest half of an inventory restore built from a relay backup (dp-relay
 * {@code player-backups.js}): one ECP slot's stacks, put back slot for slot.
 *
 * <p>It applies only while the player's live chest IS that slot
 * ({@link EnderChestLockBridge#effectiveSlotKey}), so a backup of the Hard chest can never land in the
 * Normal one, or in Free Play. Whatever was already in a slot being restored goes into a "Before
 * restore" chest in their inventory, like the inventory half. ECP is then checkpointed so the result is
 * on disk at once.</p>
 */
public final class EnderChestRestore {

    private static final Logger LOGGER = LogUtils.getLogger();

    private EnderChestRestore() {}

    /** What placing a chest would do. Pure; for tests. */
    public record Plan<T>(Map<Integer, T> placements, List<T> displaced, int skipped) {}

    /** True when {@code chest} is for the slot {@code player}'s live Ender Chest stands for. */
    public static boolean matchesLiveSlot(ServerPlayer player, EnderChest chest) {
        return chest.slot().equals(EnderChestLockBridge.effectiveSlotKey(player));
    }

    /**
     * Plan placing {@code targets} (chest slot → stack) into a chest of {@code size} slots. A slot
     * outside the chest, or named twice, is skipped; an occupied one has its stack displaced.
     */
    public static <T> Plan<T> plan(List<Map.Entry<Integer, T>> targets, int size, IntFunction<T> current,
                                   Predicate<T> isEmpty) {
        Map<Integer, T> placements = new LinkedHashMap<>();
        List<T> displaced = new ArrayList<>();
        int skipped = 0;
        for (Map.Entry<Integer, T> t : targets) {
            int slot = t.getKey();
            if (slot < 0 || slot >= size || placements.containsKey(slot)) {
                skipped++;
                continue;
            }
            T existing = current.apply(slot);
            if (existing != null && !isEmpty.test(existing)) displaced.add(existing);
            placements.put(slot, t.getValue());
        }
        return new Plan<>(Collections.unmodifiableMap(placements), List.copyOf(displaced), skipped);
    }

    /**
     * Put {@code chest}'s stacks into {@code player}'s live Ender Chest. Returns the stacks placed, or
     * -1 when the live chest is a different slot (nothing changed). Displaced stacks come back as a list
     * for the caller to pack into its "Before restore" chests.
     */
    public static int apply(ServerPlayer player, EnderChest chest, List<ItemStack> displacedOut) {
        if (!matchesLiveSlot(player, chest)) return -1;
        HolderLookup.Provider registries = player.registryAccess();
        PlayerEnderChestContainer live = player.getEnderChestInventory();
        List<Map.Entry<Integer, ItemStack>> targets = new ArrayList<>();
        for (Stack s : chest.items()) {
            ItemStack stack = parse(registries, s);
            if (!stack.isEmpty()) targets.add(Map.entry(s.slot(), stack));
        }
        Plan<ItemStack> plan = plan(targets, live.getContainerSize(), live::getItem, ItemStack::isEmpty);
        for (Map.Entry<Integer, ItemStack> e : plan.placements().entrySet()) live.setItem(e.getKey(), e.getValue());
        displacedOut.addAll(plan.displaced());
        ReopenedEnderChest.rebase(player);
        try {
            EnderChestStore.checkpoint(player);
        } catch (RuntimeException | LinkageError e) {
            // ECP saves again at logout; this only makes it crash-proof sooner.
            LOGGER.warn("[DungeonTrain] Ender Chest restore: ECP checkpoint failed: {}", e.toString());
        }
        return plan.placements().size();
    }

    private static ItemStack parse(HolderLookup.Provider registries, Stack s) {
        try {
            return ItemStack.parse(registries, TagParser.parseTag(s.nbt())).orElse(ItemStack.EMPTY);
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Ender Chest restore: skipping unreadable stack in slot {} ({}): {}",
                s.slot(), s.id(), e.toString());
            return ItemStack.EMPTY;
        }
    }
}

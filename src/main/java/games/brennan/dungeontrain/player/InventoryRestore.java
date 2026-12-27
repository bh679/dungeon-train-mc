package games.brennan.dungeontrain.player;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import games.brennan.dungeontrain.net.relay.InventoryRestoreClient;
import games.brennan.dungeontrain.net.relay.InventoryRestoreClient.Outcome;
import games.brennan.dungeontrain.net.relay.InventoryRestoreClient.Restore;
import games.brennan.dungeontrain.net.relay.InventoryRestoreClient.Stack;
import net.minecraft.ChatFormatting;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Applies an admin-queued, one-time inventory restore to a player (server thread only).
 *
 * <p>Rules, in order:</p>
 * <ol>
 *   <li><b>Never into Free Play.</b> A run that {@link RunIntegrity#isCheated} gets nothing and the
 *       restore stays pending on the relay. Restoring never reads or clears {@code RUN_CHEATED}, so
 *       it can't launder a cheated run.</li>
 *   <li><b>A {@code run} block waits for a lone player.</b> Returning someone to their depth
 *       replaces the world's train, so with anyone else online the whole restore stays pending
 *       ({@link RunRestore}).</li>
 *   <li><b>Once per install.</b> The id is written to {@value #APPLIED_FILE} before any item moves,
 *       so a lost ack can't make it apply twice here.</li>
 *   <li><b>Once, full stop.</b> Right before applying, the relay is asked for a one-time go-ahead
 *       ({@link InventoryRestoreClient#claim}) with a fresh nonce and this world's id; it says yes to
 *       one claim only, signed. No yes, nothing moves, and the restore stays on the relay.</li>
 *   <li><b>Nothing is deleted.</b> Each restored stack takes its snapshot slot; whatever the
 *       player held there is packed into "Before restore" chest items (see
 *       {@link RestorePlacement}).</li>
 *   <li><b>Progress only adds.</b> Advancements and perk unlocks are merged into what the player has
 *       ({@link ProgressRestore}).</li>
 * </ol>
 */
public final class InventoryRestore {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String APPLIED_FILE = "restores-applied.txt";

    private InventoryRestore() {}

    /** Apply {@code restore} to {@code player} if allowed, and ack the relay. */
    public static void apply(ServerPlayer player, Restore restore) {
        String name = player.getName().getString();
        if (RunIntegrity.isOffRecord(player)) {
            LOGGER.warn("[DungeonTrain] Inventory restore {} for {} held: this run is Free Play", restore.id(), name);
            player.sendSystemMessage(Component.translatable("chat.dungeontrain.restore.waiting")
                .withStyle(ChatFormatting.GRAY));
            return;
        }
        PlayerRunState runState = null;
        if (restore.run() != null) {
            String blocked = RunRestore.blockedReason(player);
            if (blocked != null) {
                // Admin-only and never advertised, so no chat line: it stays pending for the next login.
                LOGGER.warn("[DungeonTrain] Inventory restore {} for {} held: its run can't apply ({})",
                    restore.id(), name, blocked);
                return;
            }
            runState = RunRestore.decode(restore.run());
        }
        if (restore.enderChest() != null && restore.all().isEmpty() && restore.xpLevels() < 0
                && restore.run() == null && restore.progress() == null && !EnderChestRestore.matchesLiveSlot(player, restore.enderChest())) {
            // Chest-only: skipping the chest would waste the whole restore, so it waits for a login
            // in that slot (the right difficulty, say). Admin-only, so no chat line.
            LOGGER.warn("[DungeonTrain] Inventory restore {} for {} held: its Ender Chest is for slot '{}', live is '{}'",
                restore.id(), name, restore.enderChest().slot(),
                games.brennan.dungeontrain.compat.EnderChestLockBridge.effectiveSlotKey(player));
            return;
        }
        Path dir = PlayerDataPaths.dir(PlayerDataPaths.OUTBOX);
        if (isApplied(dir, restore.id())) {
            LOGGER.info("[DungeonTrain] Inventory restore {} already applied on this install; re-acking", restore.id());
            InventoryRestoreClient.ack(player.getUUID(), restore.id(),
                new Outcome(true, "already_applied_here", 0, 0, 0));
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null || !CLAIMING.add(restore.id())) return;   // a claim for it is already out
        UUID uuid = player.getUUID();
        String nonce = InventoryRestoreClient.newNonce();
        PlayerRunState decoded = runState;
        InventoryRestoreClient.claim(uuid, restore.id(), nonce, worldId(server), yes -> server.execute(() -> {
            CLAIMING.remove(restore.id());
            if (!yes) {
                LOGGER.warn("[DungeonTrain] Inventory restore {} for {} held: the relay gave no go-ahead", restore.id(), name);
                return;
            }
            ServerPlayer now = server.getPlayerList().getPlayer(uuid);
            if (now == null || !now.isAlive() || RunIntegrity.isOffRecord(now)) {
                // Claimed but can't land: tell the relay so the operator sees it and can queue it again.
                LOGGER.warn("[DungeonTrain] Inventory restore {} for {} claimed, but the player left or changed run", restore.id(), name);
                InventoryRestoreClient.ack(uuid, restore.id(), new Outcome(false, "gone_after_claim", 0, 0, 0));
                return;
            }
            applyClaimed(now, restore, decoded, dir);
        }));
    }

    /** Restore ids with a claim in flight (server thread only), so a second login can't claim twice. */
    private static final java.util.Set<String> CLAIMING = new java.util.HashSet<>();

    /** Server stopped: forget claims in flight (their answers find no server to land on). */
    public static void clearClaims() {
        CLAIMING.clear();
    }

    /**
     * This world's id for a claim: opaque, stable for the save, the same on every relay call. The
     * nonce is what makes a claim one-time; the world is recorded so the operator can see where it went.
     */
    static String worldId(MinecraftServer server) {
        return games.brennan.dungeontrain.util.WorldIds.of(server);
    }

    /** The claimed restore, applied: marker first, then the items, run and chest, then the ack. Server thread. */
    private static void applyClaimed(ServerPlayer player, Restore restore, PlayerRunState runState, Path dir) {
        String name = player.getName().getString();
        if (!markApplied(dir, restore.id())) {
            // Without the marker a lost ack could apply it twice. It is claimed now, so say so: the
            // operator sees the decline and can queue it again once the disk is writable.
            LOGGER.warn("[DungeonTrain] Inventory restore {} for {} not applied: couldn't record it as applied", restore.id(), name);
            InventoryRestoreClient.ack(player.getUUID(), restore.id(), new Outcome(false, "marker_unwritable", 0, 0, 0));
            return;
        }
        Outcome outcome = place(player, restore);
        if (restore.enderChest() != null) outcome = placeChest(player, restore, outcome);
        if (restore.progress() != null) outcome = ProgressRestore.apply(player, restore.progress(), outcome);
        if (runState != null && RunRestore.apply(player, restore.run(), runState)) {
            outcome = outcome.withRelocatedX(restore.run().x());
        }
        LOGGER.info("[DungeonTrain] Inventory restore {} applied for {} ({}): placed={} displaced={} skipped={} xpLevels={} chestPlaced={} advancementsAdded={} perksRaised={}",
            restore.id(), name, player.getUUID(), outcome.placed(), outcome.displaced(), outcome.skipped(),
            restore.xpLevels(), outcome.chestPlaced(), outcome.advancementsAdded(), outcome.perksRaised());
        if (restore.hasItems()) {
            say(player, outcome.displaced() > 0
                ? "chat.dungeontrain.restore.applied_with_chest" : "chat.dungeontrain.restore.applied");
        }
        if (outcome.advancementsAdded() != null) say(player, "chat.dungeontrain.restore.progress");
        InventoryRestoreClient.ack(player.getUUID(), restore.id(), outcome);
    }

    private static void say(ServerPlayer player, String key) {
        player.sendSystemMessage(Component.translatable(key).withStyle(ChatFormatting.GREEN));
    }

    private static Outcome place(ServerPlayer player, Restore restore) {
        HolderLookup.Provider registries = player.registryAccess();
        Inventory inv = player.getInventory();

        List<RestorePlacement.Target<ItemStack>> targets = new ArrayList<>();
        int unreadable = 0;
        for (Stack s : restore.all()) {
            ItemStack stack = parse(registries, s);
            if (stack.isEmpty()) {
                unreadable++;
                continue;
            }
            targets.add(new RestorePlacement.Target<>(s.slot(), stack));
        }

        RestorePlacement.Plan<ItemStack> plan = RestorePlacement.plan(targets, inv::getItem, ItemStack::isEmpty);
        for (Map.Entry<Integer, ItemStack> e : plan.placements().entrySet()) {
            inv.setItem(e.getKey(), e.getValue());
        }
        // Chests go in after the restored stacks so they only use slots the snapshot left free.
        for (List<ItemStack> group : RestorePlacement.packIntoChests(plan.displaced())) {
            inv.placeItemBackInInventory(chestOf(group));
        }
        if (restore.xpLevels() > player.experienceLevel) {
            player.setExperienceLevels(restore.xpLevels());
        }
        player.inventoryMenu.broadcastChanges();
        return new Outcome(true, null, plan.placements().size(), plan.displaced().size(),
            plan.skipped() + unreadable);
    }

    /** The Ender Chest half (EnderChestRestore); skipped and reported when the live slot differs. */
    private static Outcome placeChest(ServerPlayer player, Restore restore, Outcome outcome) {
        List<ItemStack> displaced = new ArrayList<>();
        int placed = EnderChestRestore.apply(player, restore.enderChest(), displaced);
        if (placed < 0) {
            String live = games.brennan.dungeontrain.compat.EnderChestLockBridge.effectiveSlotKey(player);
            LOGGER.warn("[DungeonTrain] Inventory restore {}: Ender Chest for slot '{}' skipped, live slot is '{}'",
                restore.id(), restore.enderChest().slot(), live);
            return outcome.withChest(0, "chest_slot_mismatch:" + live);
        }
        for (List<ItemStack> group : RestorePlacement.packIntoChests(displaced)) {
            player.getInventory().placeItemBackInInventory(chestOf(group));
        }
        player.inventoryMenu.broadcastChanges();
        return outcome.withDisplaced(outcome.displaced() + displaced.size()).withChest(placed, null);
    }

    private static ItemStack parse(HolderLookup.Provider registries, Stack s) {
        try {
            return ItemStack.parse(registries, TagParser.parseTag(s.nbt())).orElse(ItemStack.EMPTY);
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Inventory restore: skipping unreadable stack in slot {} ({}): {}",
                s.slot(), s.id(), e.toString());
            return ItemStack.EMPTY;
        }
    }

    /** A chest item that places down holding {@code stacks}. */
    private static ItemStack chestOf(List<ItemStack> stacks) {
        ItemStack chest = new ItemStack(Items.CHEST);
        chest.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(stacks));
        chest.set(DataComponents.CUSTOM_NAME, Component.translatable("item.dungeontrain.restore_chest"));
        return chest;
    }

    static boolean isApplied(Path dir, String id) {
        Path file = dir.resolve(APPLIED_FILE);
        if (!Files.isRegularFile(file)) return false;
        try {
            return Files.readAllLines(file).stream().anyMatch(line -> line.trim().equals(id));
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Inventory restore: couldn't read {}: {}", file, e.toString());
            // Unreadable marker: treat as applied so nothing can double-apply.
            return true;
        }
    }

    static boolean markApplied(Path dir, String id) {
        try {
            Files.createDirectories(dir);
            Files.writeString(dir.resolve(APPLIED_FILE), id + "\n",
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            return true;
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Inventory restore: couldn't record {} as applied: {}", id, e.toString());
            return false;
        }
    }
}

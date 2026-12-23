package games.brennan.dungeontrain.player;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.chest.ChestWrites;
import games.brennan.dungeontrain.compat.BackpackContents;
import games.brennan.dungeontrain.compat.EnderChestLockBridge;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import games.brennan.dungeonperks.perks.PerksGate;
import games.brennan.dungeonperks.perks.effects.alchemist.PocketBrewing;
import games.brennan.enderchestpersistence.EnderChestStore;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * Where perks are on, a death takes everything: the only things that last from one life to the next are
 * what the player put in their Dungeon Chest or a chest in their tribute room. So the tribute room hands
 * back no kit, whatever is carried out of it is gone ({@link #strip}), and the next run wipes the Ender
 * Chest ({@code client.menu.NewRunWarning}).
 *
 * <p>Players had their Ender Chest full when this rule arrived, so what it held the first time they played
 * with perks on ({@link EnderChestOlderItems}) is safe until they have stood in their tribute room with that
 * chest and left it. Not every way into a new run passes through the room. What they add meanwhile is wiped
 * as usual ({@link EnderChestKeep}).</p>
 *
 * <p>Free Play keeps the old rules: it is a sandbox (keepInventory is one of the ways in) and its Ender
 * Chest is a locker walled off from every legit one ({@code EnderChestLockBridge}).</p>
 */
public final class LoseAllOnDeath {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * The chest slot each player has stood in their tribute room with, this session. Written on the server thread;
     * the new-run warning reads it from the client's.
     */
    private static final Map<UUID, String> VISITED = new ConcurrentHashMap<>();

    private LoseAllOnDeath() {}

    /** Whether the rule holds for {@code player} on this server right now. */
    public static boolean applies(ServerPlayer player) {
        return applies(PerksGate.isOn(), EnderChestLockBridge.usesFreePlayChest(player));
    }

    /** The rule itself: perks on and a legit run. */
    public static boolean applies(boolean perksOn, boolean freePlay) {
        return perksOn && !freePlay;
    }

    /**
     * Whether a new run should be confirmed first: the rule holds and there is something to lose, carried
     * or in the Ender Chest.
     */
    public static boolean warnBeforeNewRun(boolean rule, int carriedStacks, int enderChestStacks) {
        return rule && (carriedStacks > 0 || enderChestStacks > 0);
    }

    /**
     * {@code player} has joined and their Ender Chest is loaded: where the rule holds, note what this one
     * holds, once, before they can add to it.
     */
    public static void noteOlderItems(ServerPlayer player) {
        if (!applies(player)) return;
        Path file = EnderChestStore.file(player.getUUID());
        String slot = EnderChestLockBridge.effectiveSlotKey(player);
        boolean noted = EnderChestOlderItems.read(file, slot, player.registryAccess()).isPresent();
        List<ItemStack> chest = player.getEnderChestInventory().getItems();
        playedBeforeNow(EnderChestOlderItems.playedBefore(file), EnderChestOlderItems.hasAnyEntry(file), noted,
            chest.stream().anyMatch(s -> !s.isEmpty()))
            .ifPresent(playedBefore -> EnderChestOlderItems.markPlayedBefore(file, playedBefore));
        if (noted) return;
        if (EnderChestOlderItems.write(file, slot, new EnderChestOlderItems.Entry(false, chest), player.registryAccess())) {
            LOGGER.info("[DungeonTrain] Ender Chest of {} ({}): {} stack(s) from before are safe until their tribute room",
                player.getGameProfile().getName(), slot, chest.stream().filter(s -> !s.isEmpty()).count());
        }
    }

    /**
     * Whether they played before perks, when that should be written now; empty to leave it. Decided once from the
     * notes already made (only a player from before this was written has any), then set by any chest first noted
     * with something in it, which can only have been put there before perks.
     *
     * @param stored      what the file says, empty when never decided
     * @param hadEntries  the file already noted some chest
     * @param slotNoted   this chest was noted before
     * @param chestHasItems this chest holds anything now
     */
    static Optional<Boolean> playedBeforeNow(Optional<Boolean> stored, boolean hadEntries, boolean slotNoted,
                                             boolean chestHasItems) {
        boolean fromThisChest = !slotNoted && chestHasItems;
        if (stored.isEmpty()) return Optional.of(hadEntries || fromThisChest);
        return !stored.get() && fromThisChest ? Optional.of(true) : Optional.empty();
    }

    /**
     * The player {@code id} sees their tribute room around them. From any thread: the server thread notes it, and
     * whatever it is asked afterwards (the new run's wipe) sees the visit.
     */
    public static void noteVisit(MinecraftServer server, UUID id) {
        noteVisit(server, () -> server.getPlayerList().getPlayer(id));
    }

    /** {@link #noteVisit(MinecraftServer, UUID)}, with {@code player} looked up on {@code serverThread} only. */
    static void noteVisit(Executor serverThread, Supplier<@Nullable ServerPlayer> player) {
        serverThread.execute(() -> {
            ServerPlayer visitor = player.get();
            if (visitor != null) visitedTributeRoom(visitor);
        });
    }

    /** {@code player} sees their tribute room around them: they can save what is in this chest. Server thread. */
    private static void visitedTributeRoom(ServerPlayer player) {
        VISITED.put(player.getUUID(), EnderChestLockBridge.effectiveSlotKey(player));
    }

    /** The server stopped: whoever joins next starts over. */
    public static void forgetVisits() {
        VISITED.clear();
    }

    /** What a new run would leave in {@code player}'s Ender Chest, and what it would take. Changes nothing. */
    public static EnderChestKeep whatStays(ServerPlayer player) {
        List<ItemStack> chest = player.getEnderChestInventory().getItems();
        if (!applies(player)) return EnderChestKeep.all(chest);
        String slot = EnderChestLockBridge.effectiveSlotKey(player);
        return whatStays(chest, slot.equals(VISITED.get(player.getUUID())),
            EnderChestOlderItems.read(EnderChestStore.file(player.getUUID()), slot, player.registryAccess()));
    }

    /** The rule itself: nothing once they have had their chance, else what was there before, else all of it. */
    static EnderChestKeep whatStays(List<ItemStack> chest, boolean visited, Optional<EnderChestOlderItems.Entry> older) {
        if (visited) return EnderChestKeep.none(chest);
        if (older.isEmpty()) return EnderChestKeep.all(chest);
        return older.get().released() ? EnderChestKeep.none(chest) : EnderChestKeep.of(chest, older.get().items());
    }

    /**
     * A new run is starting: empty {@code player}'s live Ender Chest when the rule holds, but for what is
     * still safe ({@link #whatStays}). A copy is written first, and without one nothing is taken. The live chest is
     * the current profile's slot (one per difficulty, {@code EnderChestLockBridge}), and EnderChestPersistence
     * saves it at logout, so only this profile's chest is wiped.
     *
     * @return true when anything was taken
     */
    public static boolean wipeEnderChest(ServerPlayer player) {
        if (!applies(player)) return false;
        String name = player.getGameProfile().getName();
        String slot = EnderChestLockBridge.effectiveSlotKey(player);
        boolean visited = slot.equals(VISITED.get(player.getUUID()));
        EnderChestKeep plan = whatStays(player);
        PlayerEnderChestContainer chest = player.getEnderChestInventory();
        if (!plan.lost().isEmpty() && !copies().keep(player.getUUID(), slot, () -> chest.createTag(player.registryAccess()),
                System.currentTimeMillis())) {
            LOGGER.error("[DungeonTrain] new run: {}'s Ender Chest could not be copied, so it is left as it is", name);
            return false;
        }
        if (!plan.lost().isEmpty()) ChestWrites.write(player, "new run", () -> set(chest, plan.kept()));
        noteWhatStayed(player, slot, visited, plan);
        LOGGER.info("[DungeonTrain] new run: {}'s Ender Chest ({}): {} stack(s) wiped, {} older item(s) kept",
            name, slot, plan.lost().size(), plan.keptCount());
        return !plan.lost().isEmpty();
    }

    /** What is safe from now on: nothing after a visit, else only what is still there, so it never grows back. */
    private static void noteWhatStayed(ServerPlayer player, String slot, boolean visited, EnderChestKeep plan) {
        Path file = EnderChestStore.file(player.getUUID());
        Optional<EnderChestOlderItems.Entry> now = EnderChestOlderItems.read(file, slot, player.registryAccess());
        if (now.isPresent() && now.get().released()) return;
        EnderChestOlderItems.write(file, slot,
            visited ? EnderChestOlderItems.Entry.RELEASED : new EnderChestOlderItems.Entry(false, plan.older()),
            player.registryAccess());
    }

    private static void set(Container chest, List<ItemStack> stacks) {
        for (int slot = 0; slot < stacks.size(); slot++) chest.setItem(slot, stacks.get(slot));
    }

    private static EnderChestWipeCopies copies() {
        return new EnderChestWipeCopies(PlayerDataPaths.dir(PlayerDataPaths.CHEST_WIPED));
    }

    /**
     * Empty everything {@code player} carries: inventory (armour and offhand included), XP, the Edible
     * Backpacks slots and the Pocket Brewing stand.
     */
    public static void strip(ServerPlayer player) {
        player.getInventory().clearContent();
        player.setExperienceLevels(0);
        player.setExperiencePoints(0);
        BackpackContents.clear(player);
        PocketBrewing.stand(player).clearContent();
        player.containerMenu.broadcastChanges();
    }
}

package games.brennan.dungeontrain.backup;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.advancement.ProgressBackup;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestCommit;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.chest.ChestGuard;
import games.brennan.dungeontrain.client.VersionInfo;
import games.brennan.dungeontrain.compat.EnderChestLockBridge;
import games.brennan.dungeontrain.event.NetworkConsentMirror;
import games.brennan.dungeontrain.vault.VaultWatch;
import games.brennan.dungeonperks.perks.PerkProfiles;
import games.brennan.enderchestpersistence.EnderChestStore;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Backs a player's Ender Chest and playerdata up to the relay each time they leave a world: Save &amp;
 * Quit in singleplayer and a logout on a server both fire {@link PlayerEvent.PlayerLoggedOutEvent}, as
 * does every player on a server that is stopping.
 *
 * <p>Also while they play: each change to their live Ender Chest restarts a 30 s countdown, and when it
 * runs out the same snapshot (chest, inventory, playerdata) goes up as an {@code echest_change} backup.
 * Never within 2 min of the previous one; changes in that window wait for it ({@link BackupDebounce}).</p>
 *
 * <p>A new advancement or perk unlock restarts the same countdown ({@link #progressChanged}); a backup
 * caused only by those is a {@code progress_change}. Every backup carries the player's whole progress
 * ({@link PlayerProgressSnapshot}), whatever caused it.</p>
 *
 * <p>So does a change to their Dungeon Chest or Tribute Chest ({@link #keptChestChanged}): a {@code chest_change}.
 * Every backup carries both chests whole ({@link ChestsSnapshot}).</p>
 *
 * <p>A nap prompt takes one at once ({@link #backUpNow}), to know whether the relay has the player's items.</p>
 *
 * <p>Only with internet consent. {@link NetworkConsentMirror} forgets the player during logout, so the
 * answer is read at {@link EventPriority#HIGHEST} and the backup taken at {@link EventPriority#LOWEST},
 * after ECP's own logout save has written its store file. Free Play runs are backed up too, marked
 * {@code freePlay}, so an admin can tell them apart.</p>
 *
 * <p>Everything here is copies on the server thread; the ECP file read, JSON and upload happen on
 * {@link PlayerBackupSpool}'s worker. Anything left unsent goes out when the next world starts.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PlayerBackupEvents {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Players leaving with consent granted, between the HIGHEST and LOWEST logout handlers. */
    private static final Set<UUID> LEAVING_WITH_CONSENT = ConcurrentHashMap.newKeySet();
    private static volatile boolean stopping = false;
    /** The current stop's captures, submitted once the players are saved (server thread). */
    private static final Map<UUID, PlayerBackupSnapshot.Captured> STOP_CAPTURES = new LinkedHashMap<>();
    /** How long a stop waits for logout backups to reach the spool. */
    static final Duration STOP_WAIT = Duration.ofSeconds(5);
    /** 5 min between tries at sending nap wakes the relay has not taken yet. */
    private static final int WAKE_RETRY_TICKS = 5 * 60 * 20;
    /** Ender Chest change countdowns; server thread only. */
    private static final BackupDebounce DEBOUNCE = new BackupDebounce();
    /** Players whose pending countdown includes an Ender Chest change. */
    private static final Set<UUID> CHEST_CHANGED = new java.util.HashSet<>();
    /** Players whose pending countdown includes a Dungeon or Tribute Chest change. */
    private static final Set<UUID> KEPT_CHANGED = new java.util.HashSet<>();
    /** Chest containers already carrying our listener (weak: they go with their player object). */
    private static final Set<Container> WATCHED = Collections.newSetFromMap(new WeakHashMap<>());

    private PlayerBackupEvents() {}

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        stopping = false;
        PlayerBackupSpool.get().drain();
        PlayerBackupSpool.perksStarts().drain();
        // Naps saved offline, or as the game closed (a crash nap at the title screen), go up now.
        PlayerBackupSpool.naps().drain();
    }

    /**
     * A dedicated server's stop saves its players but never logs them out (no logout event fires), so
     * the stop backs them up itself. Captured here, while internet consent is still known; submitted at
     * {@link #onServerStopped}, after the player saves, so ECP's store file (written on each player save)
     * is the one read. A logout that does fire during the stop (an integrated server) replaces it.
     */
    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        stopping = true;
        STOP_CAPTURES.clear();
        for (ServerPlayer player : List.copyOf(event.getServer().getPlayerList().getPlayers())) {
            if (!NetworkConsentMirror.isGranted(player)) continue;
            try {
                STOP_CAPTURES.put(player.getUUID(), capture(player, "server_stop"));
            } catch (RuntimeException e) {
                LOGGER.warn("[DungeonTrain] Player backup (server_stop) for {} skipped: {}",
                    player.getName().getString(), e.toString());
            }
        }
    }

    /**
     * Every logout backup of the stop has been submitted by now (players are removed after the stopping
     * event). Wait, bounded, for them to reach the spool, so a daemon worker isn't cut off by the JVM
     * exiting. Only local file writes are waited for; uploads go out when a world next starts.
     */
    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        STOP_CAPTURES.forEach(PlayerBackupEvents::submit);
        STOP_CAPTURES.clear();
        CHEST_CHANGED.clear();
        KEPT_CHANGED.clear();
        PerkProfiles.onServerStopped();
        PlayerBackupSpool.get().awaitStores(STOP_WAIT);
        PlayerBackupSpool.napWakes().awaitStores(STOP_WAIT); // a nap used up by this very logout
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void noteConsent(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && NetworkConsentMirror.isGranted(player)) {
            LEAVING_WITH_CONSENT.add(player.getUUID());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void backUp(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        CHEST_CHANGED.remove(player.getUUID());
        KEPT_CHANGED.remove(player.getUUID());
        DEBOUNCE.forget(player.getUUID()); // this backup covers any pending chest change
        if (!LEAVING_WITH_CONSENT.remove(player.getUUID())) return;
        STOP_CAPTURES.remove(player.getUUID()); // this later backup replaces the stop's capture
        takeBackup(player, stopping ? "server_stop" : "logout");
    }

    // --- Ender Chest change backups ------------------------------------------------------------

    /** Watch the live chest once ECP has filled it (LOWEST), so loading it at login is not a "change". */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) watch(player);
    }

    /** Respawn and dimension return make a new player object with a new chest container. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onClone(PlayerEvent.Clone event) {
        if (event.getEntity() instanceof ServerPlayer player) watch(player);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (stopping || server.getTickCount() % 20 != 0) return;
        if (server.getTickCount() % WAKE_RETRY_TICKS == 0) PlayerBackupSpool.napWakes().drain();
        long now = System.currentTimeMillis();
        for (UUID uuid : DEBOUNCE.due(now)) {
            ServerPlayer player = server.getPlayerList().getPlayer(uuid);
            String trigger = trigger(CHEST_CHANGED.contains(uuid), KEPT_CHANGED.contains(uuid));
            if (player != null && NetworkConsentMirror.isGranted(player)) takeBackup(player, trigger);
            // After the copy: it stages an open Dungeon Chest itself, which is no news.
            CHEST_CHANGED.remove(uuid);
            KEPT_CHANGED.remove(uuid);
            if (player == null) DEBOUNCE.forget(uuid);
            else DEBOUNCE.ran(uuid, now);
        }
    }

    /** {@code player} just earned an advancement their profile keeps, or unlocked a perk. Server thread. */
    public static void progressChanged(ServerPlayer player) {
        DEBOUNCE.changed(player.getUUID(), System.currentTimeMillis());
    }

    /** {@code player}'s Dungeon Chest or Tribute Chest now holds something else. Server thread. */
    public static void keptChestChanged(UUID player) {
        KEPT_CHANGED.add(player);
        DEBOUNCE.changed(player, System.currentTimeMillis());
    }

    /** What a countdown's backup is called: the Ender Chest first, then the kept chests, else progress. */
    static String trigger(boolean enderChest, boolean keptChest) {
        return enderChest ? "echest_change" : keptChest ? "chest_change" : "progress_change";
    }

    private static void watch(ServerPlayer player) {
        PlayerEnderChestContainer chest = player.getEnderChestInventory();
        if (!WATCHED.add(chest)) return;
        UUID uuid = player.getUUID();
        chest.addListener(c -> {
            CHEST_CHANGED.add(uuid);
            DEBOUNCE.changed(uuid, System.currentTimeMillis());
        });
    }

    /**
     * Back {@code player} up now and tell {@code onResult} (on any thread) whether the relay took this very
     * copy. False, and no result, when there is no internet consent.
     */
    public static boolean backUpNow(ServerPlayer player, String trigger, Consumer<Boolean> onResult) {
        if (!NetworkConsentMirror.isGranted(player)) return false;
        try {
            submit(player.getUUID(), capture(player, trigger), onResult);
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Player backup ({}) for {} skipped: {}", trigger,
                player.getName().getString(), e.toString());
            onResult.accept(false);
        }
        return true;
    }

    private static void takeBackup(ServerPlayer player, String trigger) {
        try {
            submit(player.getUUID(), capture(player, trigger));
        } catch (RuntimeException e) {
            // A backup must never get in the way of play or of leaving the world.
            LOGGER.warn("[DungeonTrain] Player backup ({}) for {} skipped: {}", trigger,
                player.getName().getString(), e.toString());
        }
    }

    private static void submit(UUID uuid, PlayerBackupSnapshot.Captured captured) {
        submit(uuid, captured, null);
    }

    private static void submit(UUID uuid, PlayerBackupSnapshot.Captured captured, @Nullable Consumer<Boolean> onResult) {
        PlayerBackupSpool.get().submit(uuid, () -> PlayerBackupCheck.seal(uuid,
            PlayerBackupSnapshot.finish(captured, readEcpStore(uuid), ProgressBackup.read(uuid))), onResult);
    }

    private static PlayerBackupSnapshot.Captured capture(ServerPlayer player, String trigger) {
        ChestGuard.verify(player, "backup");
        DungeonChestCommit.stageOpen(player); // what was moved on an open screen is in the chest, not the inventory
        MinecraftServer server = player.getServer();
        String world = server != null ? server.getWorldData().getLevelName() : null;
        String liveSlot = EnderChestLockBridge.effectiveSlotKey(player);
        PlayerBackupSnapshot.Meta meta = new PlayerBackupSnapshot.Meta(
            trigger,
            world,
            player.level().getDifficulty().getKey(),
            RunIntegrity.isOffRecord(player),
            server != null && server.isDedicatedServer(),
            VersionInfo.VERSION,
            liveSlot,
            VaultWatch.fieldFor(player, liveSlot, trigger));
        CompoundTag playerdata = player.saveWithoutId(new CompoundTag());
        return PlayerBackupSnapshot.capture(player.getUUID(), player.getGameProfile().getName(), meta,
            player.registryAccess(), player.getInventory(), player.experienceLevel,
            player.getEnderChestInventory(), playerdata, PerkProfiles.backupUnlocks(player.getUUID()),
            ChestsSnapshot.current(player.getUUID()));
    }

    /** ECP's store file for {@code uuid}, read without touching ECP's cache; null if missing or unreadable. */
    static CompoundTag readEcpStore(UUID uuid) {
        try {
            Path file = EnderChestStore.file(uuid);
            if (!Files.isRegularFile(file)) return null;
            return NbtIo.readCompressed(file, NbtAccounter.create(16L * 1024 * 1024));
        } catch (Exception | LinkageError e) {
            LOGGER.debug("[DungeonTrain] Player backup: ECP store for {} unreadable: {}", uuid, e.toString());
            return null;
        }
    }
}

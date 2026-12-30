package games.brennan.dungeontrain.compat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.chest.ChestWrites;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.player.DifficultyPartition;
import games.brennan.dungeontrain.player.EnderChestCommit;
import games.brennan.dungeontrain.player.EnderChestLabel;
import games.brennan.enderchestpersistence.EnderChestStore;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import org.slf4j.Logger;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Decides which Ender Chest a player is looking at: it locks a Free Play (cheated) run onto the
 * creative-mode slot, so cheated items can never reach a legit chest, and it scopes the legit chest to
 * the player's <em>difficulty profile</em>, so each vanilla difficulty stashes separately.
 *
 * <p>The bundled EnderChestPersistence (ECP) mod already keeps a separate Ender
 * Chest per game mode. This bridge registers a {@link EnderChestStore.SlotKeyProvider}
 * that forces the slot to {@link GameType#CREATIVE}'s key whenever
 * {@link RunIntegrity#isCheated} is true — independent of the player's actual game
 * mode, so a survival-mode Free Play (e.g. via {@code /give}) is isolated too. In
 * Dungeon Train, being in creative <em>always</em> implies Free Play, so the
 * creative slot is only ever used by cheated runs anyway.</p>
 *
 * <p>{@link #engage} drives ECP's immediate live swap when a run trips Free Play
 * mid-session, so the legit chest is hidden the instant the run is tainted rather
 * than only on the next login / game-mode change.</p>
 *
 * <p>The hard reference to ECP's seam lives only inside {@link #install()} and
 * {@link #engage} (guarded by {@link #active}), mirroring
 * {@link PlayerMobSocialBridge}: the caller gates on {@code ModList.isLoaded} and
 * catches {@link Throwable}, so a bundled ECP build predating the seam degrades to
 * "no Ender Chest lock" instead of crashing mod load.</p>
 *
 * <p><b>Only while ECP holds the player.</b> ECP learns which slot a player's live chest holds when it
 * restores them at login, and forgets again when it evicts them at logout. Asked to swap outside that
 * window, it guesses the outgoing slot from the game mode ({@code survival}) and snapshots whatever the
 * live chest holds into it. On 2026-10-23 that wiped a player's survival chest (26 shulker boxes): he
 * rejoined a world with cheats on, DT's HIGHEST-priority login check flipped the session into Free Play
 * and called {@link #engage} before ECP had restored him, so the world's empty vanilla Ender Chest was
 * saved over his survival slot. {@link EnderChestLockEvents} now marks when ECP holds a player;
 * {@link #engage} before that is deferred to the end of login, and after logout begins it is dropped.</p>
 */
public final class EnderChestLockBridge {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The ECP slot key a Free Play run is locked onto (the creative chest). */
    private static final String FREE_PLAY_SLOT = GameType.CREATIVE.getSerializedName();
    private static final String DEAD_SPECTATOR_MODE = GameType.SPECTATOR.getSerializedName();

    /** True once the provider is registered against a seam-capable ECP build. */
    private static volatile boolean active = false;

    /**
     * Players ECP currently holds: restored at login and not yet logging out. Only these may be swapped
     * live — see the class comment. Maintained by {@link EnderChestLockEvents}.
     */
    private static final Set<UUID> SETTLED = ConcurrentHashMap.newKeySet();

    private EnderChestLockBridge() {}

    /**
     * Register the slot provider with ECP. Call once from common setup. The provider answers both
     * questions ECP's slot key has to encode, in priority order:
     *
     * <ol>
     *   <li>a cheated run is locked onto the creative slot, whatever else is true;</li>
     *   <li>otherwise the game-mode slot is scoped to the player's difficulty profile, so each vanilla
     *       difficulty keeps its own Ender Chest (config {@code difficultyIsolatedStash}).</li>
     * </ol>
     *
     * <p>Free Play deliberately wins: a cheated run must not be able to read or write ANY legit chest,
     * including the difficulty-scoped ones. And because {@code DifficultyPartition} gives Normal an empty
     * suffix, a Normal profile resolves to exactly the key it used before this existed — every current
     * stash stays where it is.</p>
     */
    public static void install() {
        EnderChestStore.registerSlotProvider(EnderChestLockBridge::overrideSlotKey);
        active = true;
        LOGGER.info("[DungeonTrain] Ender Chest slots installed — Free Play uses '{}'; "
                + "difficulty-isolated stash: {}.",
            FREE_PLAY_SLOT, DungeonTrainConfig.getDifficultyIsolatedStash());
    }

    /**
     * The ECP slot key {@code player}'s live Ender Chest stands for right now: ECP's own game-mode key
     * with DT's override applied. ECP 0.7.0 keeps its resolved key private, so this repeats its fold;
     * DT's provider is the only one registered. Used to label backups and to guard an Ender Chest
     * restore (player-backups on the relay).
     */
    public static String effectiveSlotKey(ServerPlayer player) {
        return slotKey(player, player.gameMode.getGameModeForPlayer());
    }

    /**
     * Is {@code player} locked onto the Free Play Ender Chest? True for every cause of Free Play.
     */
    public static boolean usesFreePlayChest(ServerPlayer player) {
        return RunIntegrity.isCheated(player);
    }

    /** {@link #effectiveSlotKey} as it would be in game mode {@code gameMode}. */
    public static String slotKey(ServerPlayer player, GameType gameMode) {
        String mode = gameMode.getSerializedName();
        if (!active) return mode;
        String override = overrideSlotKey(player, mode);
        return override != null ? override : mode;
    }

    /** DT's slot-key override, or null to keep {@code defaultKey}. See {@link #install()}. */
    private static String overrideSlotKey(ServerPlayer player, String defaultKey) {
        if (usesFreePlayChest(player)) {
            return FREE_PLAY_SLOT;
        }
        // A dead player watching the party is in spectator mode by rule, not by choice: their chest
        // stays the survival one they died with, so nothing is swapped out from under them.
        String base = DEAD_SPECTATOR_MODE.equals(defaultKey)
                && games.brennan.dungeontrain.player.spectate.DeadSpectators.is(player)
            ? GameType.SURVIVAL.getSerializedName() : defaultKey;
        String held = games.brennan.dungeontrain.cheat.OffRecordWorld.profile();
        if (held != null) {
            // Test mode and Server Test are each their own profile, like a difficulty — whatever the
            // isolation config, so such a world can never read or write a live chest (ECP takes any slot string).
            return base + DifficultyPartition.suffixFor(held);
        }
        String suffix = DungeonTrainConfig.getDifficultyIsolatedStash()
            ? DifficultyPartition.suffixFor(player.level().getDifficulty()) : "";
        String key = base + suffix;
        return key.equals(defaultKey) ? null : key; // null defers to the plain game-mode key
    }

    /**
     * Immediately swap the player's live Ender Chest onto the locked slot if their
     * run has just become Free Play. Safe to call whenever the provider is active —
     * ECP's {@code refreshSlot} is a no-op when the effective slot is unchanged.
     */
    public static void engage(ServerPlayer player) {
        if (!shouldEngage(active, SETTLED.contains(player.getUUID()))) {
            // Before ECP's restore the slot is settled at the end of login (EnderChestLockEvents);
            // after logout begins ECP's own save already writes the slot the live chest holds.
            LOGGER.debug("[DungeonTrain] Ender Chest swap for {} left to ECP — not restored yet, or leaving",
                player.getName().getString());
            return;
        }
        ChestWrites.swap(player, () -> {
            EnderChestCommit.swap(player, () -> EnderChestStore.refreshSlot(player));
        });
        // The chest now live may be one an apple was left in: it never keeps one.
        games.brennan.dungeontrain.item.CosmicAppleEnderChestSweep.clean(player);
    }

    /**
     * May the live chest be swapped right now? Only with the lock installed and only while ECP holds the
     * player. Pure, for unit tests.
     */
    static boolean shouldEngage(boolean installed, boolean settled) {
        return installed && settled;
    }

    /**
     * ECP has restored {@code player} (end of login): from now on swaps go through, starting with one
     * now, so a verdict that changed while the player was joining is applied. No-op when the slot ECP
     * restored is already the right one.
     */
    static void settle(ServerPlayer player) {
        SETTLED.add(player.getUUID());
        engage(player);
        // Only now: before the swap the live chest could still be another slot's own.
        if (active) {
            EnderChestCommit.joined(player);
            ChestWrites.joined(player);
            games.brennan.dungeontrain.item.CosmicAppleEnderChestSweep.clean(player);
            games.brennan.dungeontrain.player.LoseAllOnDeath.noteOlderItems(player);
        }
    }

    /** {@code uuid} is logging out: ECP is about to save and evict them, so no more swaps. */
    static void release(UUID uuid) {
        SETTLED.remove(uuid);
    }

    /** The server stopped: nobody is held any more. */
    static void releaseAll() {
        SETTLED.clear();
    }

    /** Whether a seam-capable ECP is present and the slot provider is registered. */
    public static boolean isActive() {
        return active;
    }

    /**
     * Whether the Free Play slot ECP has on disk for {@code uuid} holds an item at or beyond
     * {@code slot} — i.e. was written by a chest bigger than {@code slot} slots.
     *
     * <p>This is how {@code EnderChestExpansion} recognises an expanded chest without trusting its own
     * flag file: ECP's store lives in the OS app-data folder and outlives a reinstall, DT's flag lives in
     * the instance and may not. Read straight from the file ECP names, before ECP restores it — a 27-slot
     * live container would silently drop those items on restore, and the next logout would save the
     * truncated chest over the full one. Same {@code Slot}-per-entry layout vanilla writes for
     * {@code EnderItems}. Read-only, best-effort: any fault answers "no".</p>
     */
    public static boolean freePlaySlotReachesBeyond(UUID uuid, int slot) {
        if (!active) return false;
        try {
            Path file = EnderChestStore.file(uuid);
            if (!Files.isRegularFile(file)) return false;
            CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
            if (!root.contains(FREE_PLAY_SLOT, Tag.TAG_LIST)) return false;
            ListTag items = root.getList(FREE_PLAY_SLOT, Tag.TAG_COMPOUND);
            for (int i = 0; i < items.size(); i++) {
                if ((items.getCompound(i).getByte("Slot") & 255) >= slot) return true;
            }
            return false;
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] could not inspect the stored Free Play Ender Chest for {}", uuid, t);
            return false;
        }
    }

    /**
     * The title to show when {@code player} opens an Ender Chest, or empty to leave vanilla's alone —
     * see {@link EnderChestLabel}.
     *
     * <p>Built from the same inputs as the slot-key provider above, deliberately: derive the label from
     * anything else and it could name a chest other than the one being opened. Empty whenever the
     * provider isn't registered, since without ECP there is only ever the one vanilla chest and a label
     * would be describing a split that doesn't exist.</p>
     */
    public static Optional<Component> titleFor(ServerPlayer player, Component baseTitle) {
        if (!active) {
            return Optional.empty();
        }
        boolean cheated = usesFreePlayChest(player);
        if (!cheated && games.brennan.dungeontrain.cheat.ServerTest.isWorld()) {
            return EnderChestLabel.serverTestTitle(baseTitle);
        }
        if (!cheated && games.brennan.dungeonperks.perks.PerksGate.isTestWorld()) {
            return EnderChestLabel.testModeTitle(baseTitle);
        }
        return EnderChestLabel.titleFor(
            baseTitle,
            cheated,
            player.gameMode.getGameModeForPlayer(),
            player.level().getDifficulty(),
            DungeonTrainConfig.getDifficultyIsolatedStash());
    }
}

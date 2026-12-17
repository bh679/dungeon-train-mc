package games.brennan.dungeontrain.cheat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.builder.BuilderWorldLayout;
import games.brennan.dungeontrain.data.SaveFreePlayProbe;
import net.minecraft.Util;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * A singleplayer world whose last session never finished saving (the game was force-closed, or the power
 * went) runs in <b>Free Play</b> from then on (see {@link RunIntegrity}). Players and chunks are written
 * at different moments, so such a world can disagree with itself about where an item is.
 *
 * <p><b>How it is spotted.</b> A marker file goes into the world's {@code data} folder as it starts and
 * comes out once it has stopped, after the final save. Still there at the next start means there was no
 * final save. It lives in the world, so it holds however the world is opened (the Salvage card or the
 * world list). The Salvage card writes it too, for worlds last played on a version without it.</p>
 *
 * <p><b>What it remembers.</b> A second file, never deleted, says the world was reopened this way and
 * keeps what each player may still move to their own Ender Chest ({@link ReopenedEnderChest}): unlike
 * every other cause of Free Play, this one leaves the player's own chest open to what they were
 * carrying.</p>
 *
 * <p>Unless the run was Free Play already. Some causes live only in the running game (custom editor
 * content, a changed config, an unapproved mod) and can be gone by the time the world is reopened, so the
 * badge the saved host wore is read once, at the first reopening, and kept in that file. Such a world
 * stays on the Free Play Ender Chest ({@link #startedAsFreePlay}).</p>
 *
 * <p>Singleplayer only: a dedicated server's owner decides what a crash of theirs means. Train Builder
 * worlds hold no run, so they are left out.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class UncleanWorld {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String DATA_DIR = "data";
    static final String MARKER = "dungeontrain_open";
    static final String RECORD = "dungeontrain_reopened.dat";
    private static final String TAG_SINCE = "since";
    private static final String TAG_PLAYERS = "players";
    /** The run was Free Play before the world was first reopened. Absent in records from older versions. */
    private static final String TAG_WAS_FREE_PLAY = "wasFreePlay";
    /** The host's list ({@link #listOf}); everyone else's goes by uuid. */
    static final String HOST = "host";

    /** Dev builds only: {@code -Ddungeontrain.uncleanWorld=false} leaves killed test worlds alone. */
    private static final String SWITCH = "dungeontrain.uncleanWorld";

    /** The running world's data folder while this watches it, else null. */
    private static volatile Path dataDir;
    /** The running world's record, or null when it was never reopened unfinished. */
    private static volatile CompoundTag record;

    private UncleanWorld() {}

    /** Is the running world one that was reopened without a finished save? */
    public static boolean isWorldFreePlay() {
        return record != null;
    }

    /**
     * Is the running world a reopened one whose run was Free Play already? Then nothing carried out of it
     * is Ranked, and {@link RunIntegrity#isFreePlayApartFromUncleanWorld} counts it like any other cause.
     */
    public static boolean startedAsFreePlay() {
        CompoundTag r = record;
        return r != null && r.getBoolean(TAG_WAS_FREE_PLAY);
    }

    /** Why, for the chat line and the badge. */
    public static Component cause() {
        // The usual line says their own Ender Chest still takes what they carried; here it doesn't.
        if (startedAsFreePlay()) return Component.translatable("effect.dungeontrain.free_play.trigger.unknown");
        return Component.translatable("chat.dungeontrain.free_play.cause.unfinished_save");
    }

    /** Whether something stamped {@code epochMs} happened before this world was first reopened. */
    public static boolean wasBeforeReopening(long epochMs) {
        CompoundTag r = record;
        return r != null && epochMs < r.getLong(TAG_SINCE);
    }

    /** Before any level loads, so everything that asks during the load gets the right answer. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        dataDir = null;
        record = null;
        MinecraftServer server = event.getServer();
        if (server.isDedicatedServer() || isBuilderWorld(server) || switchedOff()) return;
        Path dir = server.getWorldPath(LevelResource.ROOT).resolve(DATA_DIR);
        boolean first = !wasReopened(dir.getParent());
        record = open(dir, System.currentTimeMillis(), () -> hostHadBadge(server, dir.getParent()));
        dataDir = dir;
        if (record == null) return;
        LOGGER.info("[DungeonTrain] This world was reopened without a finished save, Free Play{}.",
            startedAsFreePlay() ? " (its run already was)" : "");
        if (first) ReopenedEnderChest.listCarried(server);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onServerStopped(ServerStoppedEvent event) {
        Path dir = dataDir;
        dataDir = null;
        record = null;
        if (dir != null) close(dir);
    }

    /**
     * Was the saved host wearing the Free Play badge? Theirs alone: they are in the world whenever it runs,
     * while a guest's file can date from a visit long before the run changed.
     */
    private static boolean hostHadBadge(MinecraftServer server, Path levelDir) {
        CompoundTag host = server.getWorldData().getLoadedPlayerTag();
        return host != null && SaveFreePlayProbe.hadFreePlayBadge(levelDir,
            host.hasUUID("UUID") ? host.getUUID("UUID") : Util.NIL_UUID);
    }

    private static boolean switchedOff() {
        return DungeonTrain.isDevBuild() && "false".equalsIgnoreCase(System.getProperty(SWITCH));
    }

    private static boolean isBuilderWorld(MinecraftServer server) {
        LevelStem stem = server.registryAccess().registryOrThrow(Registries.LEVEL_STEM).get(LevelStem.OVERWORLD);
        return stem != null && stem.type().is(BuilderWorldLayout.BUILDER_DIMENSION_TYPE);
    }

    // ---- files -------------------------------------------------------------------------------------

    /**
     * Start watching the world whose data folder is {@code dir}. Returns its record when it was ever
     * reopened unfinished (starting one now if the marker is still there), else null.
     *
     * @param hadBadge whether the run was Free Play when last saved; asked only as a new record starts. A
     *                 reopened world always wears the badge, so later it would say nothing about the run.
     */
    static CompoundTag open(Path dir, long nowMs, BooleanSupplier hadBadge) {
        Path file = dir.resolve(RECORD);
        boolean first = !Files.exists(file);
        boolean marked = Files.exists(dir.resolve(MARKER));
        CompoundTag tag = null;
        if (marked || !first) {
            tag = read(file);
            if (tag == null) {
                // First time (the lists are added next), or an unreadable record: then nobody may stash
                // anything more, and the world stays marked whatever is left of the file.
                tag = new CompoundTag();
                tag.putLong(TAG_SINCE, nowMs);
                if (first && hadBadge.getAsBoolean()) tag.putBoolean(TAG_WAS_FREE_PLAY, true);
                write(file, tag);
            }
        }
        mark(dir);
        return tag;
    }

    /** The world has stopped and its final save is done. */
    static void close(Path dir) {
        try {
            Files.deleteIfExists(dir.resolve(MARKER));
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Couldn't clear the open-world marker in {}: {}", dir, e.toString());
        }
    }

    private static void mark(Path dir) {
        try {
            Files.createDirectories(dir);
            Files.writeString(dir.resolve(MARKER), "");
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Couldn't mark {} as open: {}", dir, e.toString());
        }
    }

    /** Mark a world that isn't running as never having finished saving (the Salvage card). */
    public static void markUnfinished(Path levelDir) {
        mark(levelDir.resolve(DATA_DIR));
    }

    /**
     * Is the closed save in {@code levelDir} one that was already reopened unfinished at least once? A
     * marker alone doesn't say so: every world that just crashed has one.
     */
    public static boolean wasReopened(Path levelDir) {
        return Files.exists(levelDir.resolve(DATA_DIR).resolve(RECORD));
    }

    /**
     * Was the run in the closed save {@code levelDir} Free Play before any reopening? From the record once
     * there is one, else from the badge {@code player} wears in the save.
     */
    public static boolean wasFreePlayRun(Path levelDir, UUID player) {
        if (!wasReopened(levelDir)) return SaveFreePlayProbe.hadFreePlayBadge(levelDir, player);
        CompoundTag tag = read(levelDir.resolve(DATA_DIR).resolve(RECORD));
        return tag != null && tag.getBoolean(TAG_WAS_FREE_PLAY);
    }

    static CompoundTag read(Path file) {
        if (!Files.isRegularFile(file)) return null;
        try {
            return NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Couldn't read {}: {}", file, e.toString());
            return null;
        }
    }

    private static void write(Path file, CompoundTag tag) {
        Path tmp = file.resolveSibling(RECORD + ".tmp");
        try {
            Files.createDirectories(file.getParent());
            NbtIo.writeCompressed(tag, tmp);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Couldn't write {}: {}", file, e.toString());
        }
    }

    // ---- allowances --------------------------------------------------------------------------------

    /**
     * Whose list {@code player} uses. The host's inventory is the world's, not the account's: whoever opens
     * the world is handed it, so there is one host list, however many accounts take turns.
     */
    static String listOf(ServerPlayer player) {
        return player.server.isSingleplayerOwner(player.getGameProfile()) ? HOST : player.getUUID().toString();
    }

    /** What may still be stashed from {@code list}; nothing when the world has no such list. Server thread. */
    static CarriedAllowance allowance(String list, HolderLookup.Provider registries) {
        CompoundTag r = record;
        return r == null ? CarriedAllowance.EMPTY
            : CarriedAllowance.load(r.getCompound(TAG_PLAYERS).getList(list, Tag.TAG_COMPOUND), registries);
    }

    /** Record what may still be stashed from {@code list}, on disk before this returns. Server thread. */
    static void setAllowance(String list, CarriedAllowance allowance, HolderLookup.Provider registries) {
        CompoundTag r = record;
        Path dir = dataDir;
        if (r == null || dir == null) return;
        CompoundTag next = r.copy();
        CompoundTag players = next.getCompound(TAG_PLAYERS);
        players.put(list, allowance.save(registries));
        next.put(TAG_PLAYERS, players);
        record = next;
        write(dir.resolve(RECORD), next);
    }
}

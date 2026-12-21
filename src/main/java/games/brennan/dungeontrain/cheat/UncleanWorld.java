package games.brennan.dungeontrain.cheat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.builder.BuilderWorldLayout;
import games.brennan.dungeontrain.data.SaveFreePlayProbe;
import net.minecraft.Util;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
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
 * Keeps a singleplayer run what it was when its world is reopened without a finished save (the game was
 * force-closed, froze, or the power went): <b>Ranked stays Ranked, Free Play stays Free Play</b>.
 *
 * <p>The first half needs nothing. The second does: some causes of Free Play live only in the running game
 * (custom editor content, a changed config, an unapproved mod) and can be gone by the time the world is
 * reopened. All that is left of them is the badge the saved host wore, so it is read at each such
 * reopening and, once seen, kept with the world for good.</p>
 *
 * <p>Copying items by force-closing is not handled here: whatever outlives the world is saved together with
 * the player and the containers they used ({@code world.WorldStorageSave}).</p>
 *
 * <p><b>How it is spotted.</b> A marker file goes into the world's {@code data} folder as it starts and
 * comes out once it has stopped, after the final save. Still there at the next start means there was no
 * final save. The Salvage card writes it too, for worlds last played on a version without it.</p>
 *
 * <p><b>Worlds reopened by an older version.</b> Those versions made every reopened world Free Play, badge
 * included, so there the badge says nothing about the run. Their record lacks {@link #TAG_BADGE_TRUE}: the
 * run counts as what it was before, and the badge is trusted again once the world has stopped properly.</p>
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
    /** The run was Free Play when a session of it never finished saving. */
    private static final String TAG_WAS_FREE_PLAY = "wasFreePlay";
    /** The saved Free Play badge can be believed: no older version put one on just for reopening the world. */
    private static final String TAG_BADGE_TRUE = "badgeTrue";

    /** When this version first opened a world an older one had made Free Play for being reopened. */
    private static final String TAG_HELD_UNTIL = "heldUntil";

    /** Dev builds only: {@code -Ddungeontrain.uncleanWorld=false} leaves killed test worlds alone. */
    private static final String SWITCH = "dungeontrain.uncleanWorld";

    /** The running world's data folder while this watches it, else null. */
    private static volatile Path dataDir;
    /** The running world's record, or null when it was never reopened unfinished. */
    private static volatile CompoundTag record;

    private UncleanWorld() {}

    /** Is the running world one whose run was Free Play when a session of it never finished saving? */
    public static boolean isWorldFreePlay() {
        CompoundTag r = record;
        return r != null && r.getBoolean(TAG_WAS_FREE_PLAY);
    }

    /** Why, for the chat line and the badge: what made it Free Play is no longer there to name. */
    public static Component cause() {
        return Component.translatable("effect.dungeontrain.free_play.trigger.unknown");
    }

    /**
     * Whether something stamped {@code epochMs} happened while an older version was holding this Ranked run
     * as Free Play for having been reopened.
     */
    public static boolean wasHeldAsFreePlay(long epochMs) {
        return !isWorldFreePlay() && wasHeld(record, epochMs);
    }

    /** {@code epochMs} is between the first reopening and the first start on a version that keeps it Ranked. Pure. */
    static boolean wasHeld(CompoundTag record, long epochMs) {
        return record != null && record.contains(TAG_HELD_UNTIL)
            && epochMs >= record.getLong(TAG_SINCE) && epochMs < record.getLong(TAG_HELD_UNTIL);
    }

    /** Before any level loads, so everything that asks during the load gets the right answer. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        dataDir = null;
        record = null;
        MinecraftServer server = event.getServer();
        if (server.isDedicatedServer() || isBuilderWorld(server) || switchedOff()) return;
        Path dir = server.getWorldPath(LevelResource.ROOT).resolve(DATA_DIR);
        record = open(dir, System.currentTimeMillis(), () -> hostHadBadge(server, dir.getParent()));
        dataDir = dir;
        if (record == null) return;
        LOGGER.info("[DungeonTrain] This world was once reopened without a finished save; its run is {}.",
            isWorldFreePlay() ? "Free Play, as it was then" : "still what it was");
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
     * @param hadBadge whether the saved host wore the Free Play badge; asked only when the marker is there
     */
    static CompoundTag open(Path dir, long nowMs, BooleanSupplier hadBadge) {
        Path file = dir.resolve(RECORD);
        boolean first = !Files.exists(file);
        boolean marked = Files.exists(dir.resolve(MARKER));
        CompoundTag was = first ? null : read(file);
        CompoundTag now = was;
        if (first && marked) {
            now = new CompoundTag();
            now.putLong(TAG_SINCE, nowMs);
            now.putBoolean(TAG_BADGE_TRUE, true);
        } else if (!first && was == null) {
            // Unreadable: which version wrote it is lost, so its badge can't be believed.
            now = new CompoundTag();
            now.putLong(TAG_SINCE, nowMs);
        }
        if (was != null && !was.getBoolean(TAG_BADGE_TRUE) && !was.contains(TAG_HELD_UNTIL)) {
            now = was.copy();
            now.putLong(TAG_HELD_UNTIL, nowMs);
        }
        if (now != null && marked && now.getBoolean(TAG_BADGE_TRUE) && !now.getBoolean(TAG_WAS_FREE_PLAY)
                && hadBadge.getAsBoolean()) {
            now = now.copy();
            now.putBoolean(TAG_WAS_FREE_PLAY, true);
        }
        if (now != was) write(file, now);
        mark(dir);
        return now;
    }

    /** The world has stopped and its final save is done, badge as it should be included. */
    static void close(Path dir) {
        CompoundTag tag = wasReopened(dir.getParent()) ? read(dir.resolve(RECORD)) : null;
        if (tag != null && !tag.getBoolean(TAG_BADGE_TRUE)) {
            CompoundTag settled = tag.copy();
            settled.putBoolean(TAG_BADGE_TRUE, true);
            write(dir.resolve(RECORD), settled);
        }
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
     * Was the run in the closed save {@code levelDir} Free Play? The record says so, or the badge
     * {@code player} wears in the save, where that can be believed.
     */
    public static boolean wasFreePlayRun(Path levelDir, UUID player) {
        if (!wasReopened(levelDir)) return SaveFreePlayProbe.hadFreePlayBadge(levelDir, player);
        CompoundTag tag = read(levelDir.resolve(DATA_DIR).resolve(RECORD));
        if (tag == null) return false;
        return tag.getBoolean(TAG_WAS_FREE_PLAY)
            || tag.getBoolean(TAG_BADGE_TRUE) && SaveFreePlayProbe.hadFreePlayBadge(levelDir, player);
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
}

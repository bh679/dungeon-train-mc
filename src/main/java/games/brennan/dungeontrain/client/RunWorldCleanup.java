package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.data.CrashRunState;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import games.brennan.dungeontrain.nap.NapStore;
import games.brennan.dungeontrain.portal.tribute.TributeVisitRecordStore;
import games.brennan.dungeontrain.world.RunWorldNames;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

/**
 * Removes the save folders of runs that ended in death. Dungeon Train is a new-world-per-run
 * game, so a dead run's world is not worth keeping — left alone, one folder per run piles up
 * into gigabytes.
 *
 * <p>Three ways a dead run's world goes:</p>
 * <ul>
 *   <li>Reboarding from it ({@code DeathScreenLayoutHandler.launchWorldNow}).</li>
 *   <li>Leaving it from the death screen — title or desktop
 *       ({@code DeathScreenLayoutHandler.goToTitleScreen} / {@code quitToDesktop}).</li>
 *   <li>The once-per-launch {@linkplain #sweepAsync sweep} at the first title screen, for every
 *       other way out (window closed on the death screen, a crash after death, a delete that
 *       failed) and for worlds left behind by builds that only deleted on reboard.</li>
 * </ul>
 *
 * <p>A world a nap came from always goes, whatever the toggle says (a nap and its world never both
 * exist): {@link #deleteWorldWithRetry} on the nap's save-and-quit, then again at <em>every</em>
 * title screen while a nap names it ({@link #sweepNappedAsync}), which also covers the game dying
 * between the nap being written and the delete. The nap itself lives outside the saves folder
 * ({@code NapStore}), so nothing it needs goes with the world. A world that crashed in the tribute room
 * goes the same way, for the same reason ({@code TributeVisitRecordStore}).</p>
 *
 * <p>Every path is gated the same way: the {@code deleteOnReboard} toggle (the death screen's
 * trash chip) is on, and the folder carries an auto-generated {@code "<prefix><millis>"} name.
 * The sweep additionally needs the saved player to be dead ({@link #isDeadRun}) — a run quit
 * while alive, or one the crash-recovery offer can reopen, is kept.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class RunWorldCleanup {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final String LEVEL_DAT = "level.dat";

    private static final AtomicBoolean SWEPT = new AtomicBoolean(false);

    private static final String LEVEL_DAT_OLD = "level.dat_old";

    private static final String SESSION_LOCK = "session.lock";

    /** WorldWeaver's per-world files: {@code data/wover-generator.nbt} and its siblings. */
    private static final String WOVER_FILE_PREFIX = "data/wover-";

    private static final String WOVER_FILE_SUFFIX = ".nbt";

    /** A real world holds far more; a shell holds one or two. Stops a walk early on anything big. */
    private static final int SHELL_MAX_FILES = 8;

    /** True while a napped-world sweep or retrying delete is running, so title-screen inits don't stack them. */
    private static final AtomicBoolean NAP_SWEEP_RUNNING = new AtomicBoolean(false);

    /** True while a shell sweep is running, so title-screen inits don't stack them. */
    private static final AtomicBoolean SHELL_SWEEP_RUNNING = new AtomicBoolean(false);

    /** Waits before each retry of a failed napped-world delete (a session lock can outlive the disconnect briefly). */
    static final long[] RETRY_DELAYS_MS = {250L, 500L, 1000L, 1000L};

    /**
     * Dev builds only: fail this many delete attempts, to exercise the retries and the sweep by hand.
     * Always 0 in a release build, so a launch flag can never stop a player's worlds being deleted.
     */
    private static final int FORCED_FAILURES =
            DungeonTrain.isDevBuild() ? Integer.getInteger("dungeontrain.napDeleteFailures", 0) : 0;
    private static final java.util.concurrent.atomic.AtomicInteger FORCED_LEFT =
            new java.util.concurrent.atomic.AtomicInteger(FORCED_FAILURES);

    private RunWorldCleanup() {}

    /** True when {@code levelId} is an auto-generated "<prefix><epoch-millis>" name ({@link RunWorldNames}). */
    public static boolean isAutoGeneratedWorldName(String levelId) {
        return RunWorldNames.isAutoGenerated(levelId);
    }

    /**
     * Whether a world's {@code level.dat} root tag records a dead singleplayer player. Vanilla
     * saves a player who leaves on the death screen with 0 health — that's why rejoining such a
     * world reopens the death screen. Anything missing reads as alive, so the world is kept.
     */
    public static boolean isDeadRun(CompoundTag levelDat) {
        CompoundTag data = levelDat.getCompound("Data");
        if (!data.contains("Player", Tag.TAG_COMPOUND)) return false;
        CompoundTag player = data.getCompound("Player");
        if (!player.contains("Health", Tag.TAG_ANY_NUMERIC)) return false;
        return player.getFloat("Health") <= 0.0F;
    }

    /**
     * Delete an already shut-down world's save folder via the vanilla world-list deletion path.
     * Any failure — lingering session lock, IO error, content validation — is logged and
     * swallowed; the next launch's sweep tries again.
     *
     * @return whether the folder was deleted
     */
    public static boolean deleteWorld(Minecraft mc, String levelId) {
        if (FORCED_LEFT.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
            LOGGER.warn("RunWorldCleanup: forced delete failure for '{}' (dungeontrain.napDeleteFailures).", levelId);
            return false;
        }
        try (LevelStorageSource.LevelStorageAccess access = mc.getLevelSource().createAccess(levelId)) {
            access.deleteLevel();
            LOGGER.info("RunWorldCleanup: deleted world save '{}'", levelId);
            return true;
        } catch (Exception e) {
            LOGGER.warn("RunWorldCleanup: failed to delete world save '{}'; it will remain in the world list.", levelId, e);
            return false;
        }
    }

    /**
     * Delete a napped run's world, retrying off the render thread when it fails. Only an
     * auto-generated name is ever touched. Whatever is still left is caught by the next title
     * screen's {@link #sweepNappedAsync}.
     */
    public static void deleteWorldWithRetry(Minecraft mc, String levelId) {
        if (!isAutoGeneratedWorldName(levelId)) return;
        if (deleteWorld(mc, levelId)) return;
        NAP_SWEEP_RUNNING.set(true);
        Util.ioPool().execute(() -> {
            try {
                for (long delay : RETRY_DELAYS_MS) {
                    if (!sleep(delay)) return;
                    if (!Files.exists(mc.getLevelSource().getBaseDir().resolve(levelId))) return;
                    if (deleteWorld(mc, levelId)) return;
                }
                LOGGER.warn("RunWorldCleanup: napped world '{}' still on disk; the next title screen tries again.", levelId);
            } finally {
                NAP_SWEEP_RUNNING.set(false);
            }
        });
    }

    private static boolean sleep(long ms) {
        try {
            Thread.sleep(ms);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * Every title screen: delete any world a pending nap came from. The first one in a game
     * session also runs the full dead-run sweep.
     */
    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof TitleScreen)) return;
        Minecraft mc = Minecraft.getInstance();
        if (SWEPT.compareAndSet(false, true)) {
            sweepAsync(mc);
        } else {
            sweepNappedAsync(mc);
        }
        sweepShellsAsync(mc);
    }

    /**
     * Whether a save folder is only what WorldWeaver left behind: an auto-generated run name, no
     * {@code level.dat} or {@code level.dat_old}, and nothing but {@code data/wover-*.nbt} files (plus
     * a {@code session.lock}). WorldWeaver keeps the last world's folder in a static field and, when DT
     * starts a new run through {@code WorldOpenFlows.createFreshLevel}, saves its generator settings
     * there before it moves on, re-creating a world that was just deleted. Such a folder holds no world
     * to open. {@code crashRecoveryLevelId} (may be null) is never a shell: a run that crashed before
     * vanilla's first save has no {@code level.dat} either, and crash recovery decides about it.
     *
     * @param relativeFiles every regular file in the folder, relative to it, with {@code /} separators
     */
    static boolean isWoverShell(String levelId, Collection<String> relativeFiles, String crashRecoveryLevelId) {
        if (!isAutoGeneratedWorldName(levelId) || levelId.equals(crashRecoveryLevelId)) return false;
        boolean anyWover = false;
        for (String file : relativeFiles) {
            if (isWoverFile(file)) {
                anyWover = true;
            } else if (!SESSION_LOCK.equals(file)) {
                return false;
            }
        }
        return anyWover;
    }

    private static boolean isWoverFile(String file) {
        return file.startsWith(WOVER_FILE_PREFIX) && file.endsWith(WOVER_FILE_SUFFIX)
                && file.indexOf('/', WOVER_FILE_PREFIX.length()) < 0;
    }

    /** Delete, off the render thread, every save folder that is only a WorldWeaver shell ({@link #isWoverShell}). */
    public static void sweepShellsAsync(Minecraft mc) {
        if (!SHELL_SWEEP_RUNNING.compareAndSet(false, true)) return;
        Path savesDir = mc.getLevelSource().getBaseDir();
        try {
            Util.ioPool().execute(() -> {
                try {
                    sweepShells(mc, savesDir, crashRecoveryLevelId());
                } finally {
                    SHELL_SWEEP_RUNNING.set(false);
                }
            });
        } catch (RuntimeException e) {
            SHELL_SWEEP_RUNNING.set(false);
            LOGGER.warn("RunWorldCleanup: could not start shell sweep.", e);
        }
    }

    private static String crashRecoveryLevelId() {
        try {
            return CrashRunState.read(PlayerDataPaths.root()).map(CrashRunState.RunState::levelId).orElse(null);
        } catch (RuntimeException e) {
            LOGGER.warn("RunWorldCleanup: could not read the crash-recovery record; skipping shell sweep.", e);
            return SKIP_ALL;
        }
    }

    /** Stands in for "unknown crash record": no folder is treated as a shell while it is set. */
    private static final String SKIP_ALL = "\0skip-all";

    private static void sweepShells(Minecraft mc, Path savesDir, String crashRecoveryLevelId) {
        if (SKIP_ALL.equals(crashRecoveryLevelId)) return;
        List<Path> candidates;
        try (Stream<Path> entries = Files.list(savesDir)) {
            candidates = entries
                    .filter(Files::isDirectory)
                    .filter(p -> isAutoGeneratedWorldName(p.getFileName().toString()))
                    .filter(p -> !Files.exists(p.resolve(LEVEL_DAT)) && !Files.exists(p.resolve(LEVEL_DAT_OLD)))
                    .toList();
        } catch (IOException e) {
            LOGGER.warn("RunWorldCleanup: could not list saves folder {}; skipping shell sweep.", savesDir, e);
            return;
        }
        int deleted = 0;
        for (Path world : candidates) {
            String levelId = world.getFileName().toString();
            List<String> files = relativeFiles(world);
            if (files == null || !isWoverShell(levelId, files, crashRecoveryLevelId)) continue;
            // Through the vanilla delete: a world being created right now has no level.dat either,
            // and its session lock is what makes createAccess refuse it.
            if (deleteWorld(mc, levelId)) deleted++;
        }
        if (deleted > 0) {
            LOGGER.info("RunWorldCleanup: removed {} leftover WorldWeaver-only save folder(s).", deleted);
        }
    }

    /** The folder's regular files relative to it, or null when it can't be read or is too big to be a shell. */
    private static List<String> relativeFiles(Path dir) {
        try (Stream<Path> files = Files.walk(dir)) {
            List<String> out = files.filter(Files::isRegularFile)
                    .limit(SHELL_MAX_FILES + 1L)
                    .map(p -> dir.relativize(p).toString().replace('\\', '/'))
                    .toList();
            return out.size() > SHELL_MAX_FILES ? null : out;
        } catch (IOException | UncheckedIOException e) {
            LOGGER.warn("RunWorldCleanup: could not read {}; keeping it.", dir, e);
            return null;
        }
    }

    /**
     * Worlds whose contents live on elsewhere, so they must never be opened again: one a pending nap came
     * from, and one that crashed in the tribute room (its items are put back in the next run).
     */
    private static Set<String> spentLevelIds(Path savesDir) {
        TributeVisitRecordStore visits = TributeVisitRecordStore.DEFAULT;
        visits.forgetGoneWorlds(savesDir);
        Set<String> out = new HashSet<>(NapStore.local().pendingLevelIds());
        out.addAll(visits.crashedLevelIds());
        return Set.copyOf(out);
    }

    /** Delete, off the render thread, every save folder {@link #spentLevelIds} names. */
    public static void sweepNappedAsync(Minecraft mc) {
        if (!NAP_SWEEP_RUNNING.compareAndSet(false, true)) return;
        Path savesDir = mc.getLevelSource().getBaseDir();
        try {
            Util.ioPool().execute(() -> {
                try {
                    Set<String> napped = spentLevelIds(savesDir);
                    if (!napped.isEmpty()) sweep(mc, savesDir, false, napped);
                } finally {
                    NAP_SWEEP_RUNNING.set(false);
                }
            });
        } catch (RuntimeException e) {
            NAP_SWEEP_RUNNING.set(false);
            LOGGER.warn("RunWorldCleanup: could not start napped-world sweep.", e);
        }
    }

    /** The folder names, of {@code dirNames}, that are auto-generated run worlds a pending nap came from. */
    static List<String> selectNappedWorlds(Collection<String> dirNames, Set<String> napped) {
        return dirNames.stream().filter(RunWorldCleanup::isAutoGeneratedWorldName).filter(napped::contains).toList();
    }

    /**
     * Delete every auto-named dead-run world in the saves folder, off the render thread. A world
     * that is somehow open holds its session lock, so {@code createAccess} refuses it and it is
     * skipped.
     */
    public static void sweepAsync(Minecraft mc) {
        boolean deadRuns = ClientDisplayConfig.isDeleteWorldOnReboard();
        Path savesDir = mc.getLevelSource().getBaseDir();
        Util.ioPool().execute(() -> {
            // A world a nap came from goes whatever the toggle says: a nap and its world never both exist.
            Set<String> napped = spentLevelIds(savesDir);
            if (deadRuns || !napped.isEmpty()) sweep(mc, savesDir, deadRuns, napped);
        });
    }

    private static void sweep(Minecraft mc, Path savesDir, boolean deadRuns, Set<String> napped) {
        List<Path> candidates;
        try (Stream<Path> entries = Files.list(savesDir)) {
            candidates = entries
                    .filter(Files::isDirectory)
                    .filter(p -> isAutoGeneratedWorldName(p.getFileName().toString()))
                    .toList();
        } catch (IOException e) {
            LOGGER.warn("RunWorldCleanup: could not list saves folder {}; skipping sweep.", savesDir, e);
            return;
        }
        int deleted = 0;
        long bytes = 0;
        for (Path world : candidates) {
            boolean nappedWorld = napped.contains(world.getFileName().toString());
            if (!nappedWorld && !(deadRuns && readsAsDeadRun(world) && !holdsOthers(mc, world))) continue;
            long size = folderSize(world);
            if (deleteWorld(mc, world.getFileName().toString())) {
                deleted++;
                bytes += size;
            }
        }
        if (deleted > 0) {
            LOGGER.info("RunWorldCleanup: swept {} dead-run or napped world(s), freed {} MB.",
                    deleted, bytes / (1024 * 1024));
        }
    }

    /**
     * Whether another player has saved gear in this world: a host who died with guests on, then quit,
     * leaves a save that reads as a dead run but is not theirs alone to throw away. The rule the death
     * screen's delete and a nap follow ({@link games.brennan.dungeontrain.nap.NapGuests}).
     */
    private static boolean holdsOthers(Minecraft mc, Path world) {
        boolean others = games.brennan.dungeontrain.nap.NapGuests.othersSaved(
                world.resolve("playerdata"), mc.getGameProfile().getId());
        if (others) LOGGER.info("RunWorldCleanup: dead-run world '{}' holds other players; keeping it.", world.getFileName());
        return others;
    }

    private static boolean readsAsDeadRun(Path world) {
        Path levelDat = world.resolve(LEVEL_DAT);
        if (!Files.isRegularFile(levelDat)) return false;
        try {
            return isDeadRun(NbtIo.readCompressed(levelDat, NbtAccounter.unlimitedHeap()));
        } catch (Exception e) {
            LOGGER.warn("RunWorldCleanup: could not read {}; keeping the world.", levelDat, e);
            return false;
        }
    }

    /** Best-effort folder size for the log line; 0 when it can't be measured. */
    private static long folderSize(Path dir) {
        try (Stream<Path> files = Files.walk(dir)) {
            return files.filter(Files::isRegularFile).mapToLong(p -> {
                try {
                    return Files.size(p);
                } catch (IOException e) {
                    return 0L;
                }
            }).sum();
        } catch (IOException e) {
            return 0L;
        }
    }
}

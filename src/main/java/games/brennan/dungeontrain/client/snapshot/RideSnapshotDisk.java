package games.brennan.dungeontrain.client.snapshot;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

/**
 * Per-run disk store for offloaded ride photos. Lives at
 * {@code <gameDirectory>/dungeontrain/ride-snapshots/} and holds the current run's flushed
 * photos as small (&le;640px) PNGs, with an {@code index.json} naming the run and its photos. The
 * directory is wiped on world join and on world leave by {@link RideSnapshotGallery} /
 * {@link RideSnapshotDirector}. A crash skips the leave, so the next title screen can set the photos
 * aside for the same run ({@link NapRideSnapshots#keepCrashed}) before a join wipes them.
 *
 * <p>Pure I/O — it does <em>not</em> consult the config. Whether to offload at all is decided
 * upstream (the director gates flushing on {@code diskOffloadEnabled} + performance + an open
 * menu); a lazy {@link #read} at the death screen always loads whatever file exists.</p>
 *
 * <p>Every method swallows its own I/O errors (logs, returns {@code null} / no-ops) so a failed
 * write or read can never throw into the client tick / render loop — the worst case is a photo
 * that falls back to the death screen's solid overlay.</p>
 */
public final class RideSnapshotDisk {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final AtomicLong SEQ = new AtomicLong();

    /** Held for every index write and for the wipe, so a late write can't bring a wiped folder back. */
    private static final Object INDEX_LOCK = new Object();
    /** The newest index not written yet, or null. */
    private static String pendingIndex;

    private RideSnapshotDisk() {}

    /** {@code <gameDirectory>/dungeontrain/ride-snapshots}, or {@code null} if the client isn't ready. */
    static Path runDir() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.gameDirectory == null) return null;
        return mc.gameDirectory.toPath().resolve("dungeontrain").resolve("ride-snapshots");
    }

    /**
     * Write {@code image} to a uniquely-named PNG and return its path, or {@code null} on failure.
     * Written to a {@code .tmp} sibling first and then atomically moved into place, so a crash
     * mid-write can never leave a truncated PNG that a later {@link #read} would surface as a photo.
     */
    public static Path write(NativeImage image) {
        if (image == null) return null;
        Path dir = runDir();
        if (dir == null) return null;
        Path tmp = null;
        try {
            Files.createDirectories(dir);
            long id = SEQ.incrementAndGet();
            Path target = dir.resolve("ride-" + id + ".png");
            tmp = dir.resolve("ride-" + id + ".png.tmp");
            image.writeToFile(tmp);
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (Exception atomicFailed) {
                // Some filesystems don't support ATOMIC_MOVE — fall back to a plain replace.
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
            return target;
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Ride snapshot disk write failed", e);
            deleteQuietly(tmp);
            return null;
        }
    }

    /**
     * Copy a PNG carried from an earlier world (a nap, {@link NapRideSnapshots}) into the run
     * directory under a fresh name; its path, or {@code null} on failure.
     */
    public static Path adopt(Path source) {
        Path dir = runDir();
        if (dir == null || source == null) return null;
        try {
            Files.createDirectories(dir);
            Path target = dir.resolve("ride-" + SEQ.incrementAndGet() + ".png");
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
            return target;
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Carried ride snapshot {} not adopted", source, e);
            return null;
        }
    }

    /** Write the run's index on {@code worker}; a newer one queued meanwhile replaces it. */
    static void writeIndexAsync(String json, Executor worker) {
        synchronized (INDEX_LOCK) {
            boolean queued = pendingIndex != null;
            pendingIndex = json;
            if (queued) return;
        }
        worker.execute(() -> {
            synchronized (INDEX_LOCK) {
                String newest = pendingIndex;
                pendingIndex = null;
                if (newest != null) writeIndex(runDir(), newest);
            }
        });
    }

    /** Write the run's index now, dropping any older one still queued; whether it is on disk. */
    static boolean writeIndexNow(String json) {
        synchronized (INDEX_LOCK) {
            pendingIndex = null;
            return writeIndex(runDir(), json);
        }
    }

    /** Written beside and then moved into place, so a crash mid-write leaves the previous index. */
    static boolean writeIndex(Path dir, String json) {
        if (dir == null) return false;
        Path target = dir.resolve(NapRideIndex.FILE);
        Path tmp = dir.resolve(NapRideIndex.FILE + ".tmp");
        try {
            Files.createDirectories(dir);
            Files.writeString(tmp, json, StandardCharsets.UTF_8);
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Ride photo list not written", e);
            deleteQuietly(tmp);
            return false;
        }
    }

    /** Read a previously-written PNG back into a {@link NativeImage}, or {@code null} on failure. */
    public static NativeImage read(Path path) {
        if (path == null) return null;
        try (InputStream in = Files.newInputStream(path)) {
            return NativeImage.read(in);
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Ride snapshot disk read failed for {}", path, e);
            return null;
        }
    }

    /** Delete a single offloaded file (eviction beyond the total cap). Quiet on any error. */
    public static void delete(Path path) {
        deleteQuietly(path);
    }

    /** Remove the whole run directory and its contents. Safe to call when it was never created. */
    public static void deleteRunDir() {
        Path dir = runDir();
        synchronized (INDEX_LOCK) {
            pendingIndex = null;
            if (dir == null || !Files.exists(dir)) return;
            try (Stream<Path> walk = Files.walk(dir)) {
                walk.sorted(Comparator.reverseOrder()).forEach(RideSnapshotDisk::deleteQuietly);
            } catch (Exception e) {
                LOGGER.warn("[DungeonTrain] Ride snapshot disk cleanup failed for {}", dir, e);
            }
        }
    }

    private static void deleteQuietly(Path path) {
        if (path == null) return;
        try {
            Files.deleteIfExists(path);
        } catch (Exception ignored) {
            // Best-effort: a leftover file is harmless (wiped on the next join/leave).
        }
    }
}

package games.brennan.dungeontrain.train;

import com.mojang.logging.LogUtils;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Puts {@link ContentsSnapshotStore}'s files on disk, off the server thread.
 *
 * <p>Sweeping a carriage used to gzip and write its mobs on the tick. Player lag reports caught it
 * holding the server for 1 to 24 s on a slow disk. Now the sweep queues the snapshot here and the tick
 * moves on (the same shape as {@code PortalRoomMemoryWriter}).</p>
 *
 * <h2>Never losing a mob</h2>
 * The swept entities are discarded as soon as they are captured, so from that moment the queued
 * snapshot is the only copy. It stays readable through {@link #pending} until its file has landed,
 * and a write that fails <b>stays queued</b> (in memory) rather than being dropped: the carriage's
 * mobs come back from it on approach like any other. {@link #hasBacklog} tells the sweep to stop
 * taking more while the disk is failing or behind, so those mobs stay live instead.
 *
 * <h2>Ordering</h2>
 * Every file operation, delete included, goes through one queue on one thread, and only the newest
 * operation queued for a file runs. A group restored before its write lands, or swept twice, can
 * therefore never end with a stale file. Writes go to a {@code .tmp} sibling and are moved into
 * place, so a reader never sees half a file.
 *
 * <p>Nothing on a server-thread path may wait for this class during play. {@link #flush} is for the
 * server stopping.</p>
 */
final class ContentsSnapshotWriter {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String TMP_SUFFIX = ".tmp";

    /** Writes queued (or failed) before {@link #hasBacklog} holds new sweeps back. */
    static final int MAX_QUEUED_WRITES = 8;

    private static final long FLUSH_TIMEOUT_SECONDS = 30;

    /** The newest operation queued for each file. */
    private static final Map<Path, Queued> PENDING = new ConcurrentHashMap<>();

    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "DungeonTrain-ContentsSnapshots");
        thread.setDaemon(true);
        return thread;
    });

    /** Runs before each file write, on the writer thread. Tests and dev builds use it to fake a slow or failing disk. */
    @FunctionalInterface
    interface DiskHook {
        void beforeWrite(Path file) throws IOException;
    }

    private static volatile DiskHook diskHook = file -> {};

    private ContentsSnapshotWriter() {}

    /** One queued file operation: a write of {@code snapshot}, or a delete when it is null. */
    static final class Queued {
        private final ContentsEntitySnapshot snapshot;
        private volatile boolean failed;

        private Queued(ContentsEntitySnapshot snapshot) {
            this.snapshot = snapshot;
        }

        boolean isDelete() {
            return snapshot == null;
        }

        /** The queued snapshot itself. Shared with the writer thread: read it, never change it. */
        ContentsEntitySnapshot snapshot() {
            return snapshot;
        }

        boolean failed() {
            return failed;
        }
    }

    /** Queue {@code snapshot} to be written to {@code file}. It reads back through {@link #pending} at once. */
    static void write(Path file, ContentsEntitySnapshot snapshot) {
        if (snapshot == null) throw new IllegalArgumentException("snapshot");
        Queued queued = new Queued(snapshot);
        PENDING.put(file, queued);
        WRITER.execute(() -> runWrite(file, queued));
    }

    /** Delete {@code file}. It reads as gone from this moment on. */
    static void delete(Path file) {
        Queued queued = new Queued(null);
        PENDING.put(file, queued);
        WRITER.execute(() -> runDelete(file, queued));
    }

    /** The operation still queued for {@code file}, or null when the disk is up to date. */
    static Queued pending(Path file) {
        return PENDING.get(file);
    }

    /** Files directly in {@code dir} with a write still queued (or failed). */
    static List<Path> pendingWritesIn(Path dir) {
        List<Path> out = new ArrayList<>();
        for (Map.Entry<Path, Queued> e : PENDING.entrySet()) {
            if (!e.getValue().isDelete() && dir.equals(e.getKey().getParent())) out.add(e.getKey());
        }
        return out;
    }

    /**
     * The disk is failing or behind: a write has failed and is being held in memory, or more than
     * {@link #MAX_QUEUED_WRITES} are waiting. The sweep takes nothing more until this clears.
     */
    static boolean hasBacklog() {
        int writes = 0;
        for (Queued q : PENDING.values()) {
            if (q.isDelete()) continue;
            if (q.failed) return true;
            writes++;
        }
        return writes > MAX_QUEUED_WRITES;
    }

    /**
     * Retry every failed write, then wait for everything queued to reach the disk. For the server
     * stopping only: the next start hands back the pets in these files.
     */
    static void flush() {
        for (Map.Entry<Path, Queued> e : PENDING.entrySet()) {
            Queued q = e.getValue();
            if (!q.isDelete() && q.failed) {
                q.failed = false;
                WRITER.execute(() -> runWrite(e.getKey(), q));
            }
        }
        try {
            WRITER.submit(() -> {}).get(FLUSH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            LOGGER.warn("[DungeonTrain] Contents-despawn snapshots: flush interrupted");
        } catch (ExecutionException | TimeoutException e) {
            LOGGER.warn("[DungeonTrain] Contents-despawn snapshots: flush did not finish: {}", e.toString());
        }
    }

    /** Forget everything still queued. For a server that has stopped, after {@link #flush}. */
    static void forgetSession() {
        int left = PENDING.size();
        PENDING.clear();
        if (left > 0) {
            LOGGER.warn("[DungeonTrain] Contents-despawn snapshots: {} operations never reached the disk", left);
        }
    }

    static void setDiskHook(DiskHook hook) {
        diskHook = hook == null ? file -> {} : hook;
    }

    /** Tests only: queue {@code task} on the writer, e.g. to hold it back like a slow disk. */
    static void runOnWriterForTests(Runnable task) {
        WRITER.execute(task);
    }

    private static void runWrite(Path file, Queued queued) {
        // A newer operation for this file is queued behind us, and it decides what the file holds.
        if (PENDING.get(file) != queued) return;
        long started = System.nanoTime();
        try {
            diskHook.beforeWrite(file);
            writeFile(file, queued.snapshot.toNbt());
            PENDING.remove(file, queued);
            LOGGER.debug("[despawn] snapshot {} written in {} ms", file.getFileName(), ms(System.nanoTime() - started));
        } catch (Throwable t) {
            // Held in memory: the mobs come back from here on approach. Never let one failure take the
            // writer's thread, or everything queued behind it, down.
            queued.failed = true;
            LOGGER.warn("[DungeonTrain] Failed to write contents-despawn snapshot {} — holding it in memory: {}",
                file, t.toString());
        }
    }

    private static void runDelete(Path file, Queued queued) {
        if (PENDING.get(file) != queued) return;
        try {
            Files.deleteIfExists(file);
            Files.deleteIfExists(tmpFor(file));
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Failed to delete contents-despawn snapshot {}: {}", file, e.toString());
        } finally {
            PENDING.remove(file, queued);
        }
    }

    private static void writeFile(Path file, CompoundTag tag) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = tmpFor(file);
        NbtIo.writeCompressed(tag, tmp);
        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static Path tmpFor(Path file) {
        return file.resolveSibling(file.getFileName() + TMP_SUFFIX);
    }

    private static String ms(long nanos) {
        return String.format("%.2f", nanos / 1_000_000.0);
    }
}

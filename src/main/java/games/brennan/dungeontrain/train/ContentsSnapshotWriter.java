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
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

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
 * mobs come back from it on approach like any other, and the writer retries it with a backoff until
 * the disk takes it. {@link #hasBacklog} tells the sweep to stop taking more while the disk is failing
 * or behind, so those mobs stay live instead; it clears itself once the retry lands.
 *
 * <h2>Ordering</h2>
 * Every file operation, delete included, goes through one queue on one thread, and only the newest
 * operation queued for a file runs. A group restored before its write lands, or swept twice, can
 * therefore never end with a stale file. Writes go to a {@code .tmp} sibling and are moved into
 * place, so a reader never sees half a file. A delete that fails keeps its entry too, so the group
 * keeps reading as gone while the stale file is retried.
 *
 * <h2>Stopping</h2>
 * {@link #flush} waits for the queue for as long as the disk keeps finishing operations, however
 * slow it is, and gives up only on a disk that has stopped answering. Whatever is still unwritten
 * then is reported as an error, never dropped quietly. Nothing on a server-thread path may wait for
 * this class during play.
 */
final class ContentsSnapshotWriter {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String TMP_SUFFIX = ".tmp";

    /** Writes queued (or failed) before {@link #hasBacklog} holds new sweeps back. */
    static final int MAX_QUEUED_WRITES = 8;

    private static final long DEFAULT_RETRY_BASE_MS = 5_000L;
    private static final long DEFAULT_RETRY_MAX_MS = 60_000L;
    /**
     * Generous on purpose. By the time the flush runs the world save has already gone through, so a
     * disk that never answers would have stalled the stop before this point; what reaches here is a
     * disk that is slow, and one write on it can take minutes (a pet-less write already started cannot
     * be cancelled, and the pets' write waits behind it). Giving up early is what loses the pets.
     */
    private static final long DEFAULT_NO_PROGRESS_LIMIT_MS = 5 * 60_000L;
    private static final int DEFAULT_FLUSH_RETRIES = 3;
    private static final long FLUSH_LOG_EVERY_MS = 10_000L;
    private static final long FLUSH_POLL_MS = 100L;

    /** First retry delay after a failure; doubles per attempt up to {@link #retryMaxMs}. */
    private static volatile long retryBaseMs = DEFAULT_RETRY_BASE_MS;
    private static volatile long retryMaxMs = DEFAULT_RETRY_MAX_MS;
    /** {@link #flush} gives up only when no operation has finished for this long: a hung disk. */
    private static volatile long noProgressLimitMs = DEFAULT_NO_PROGRESS_LIMIT_MS;
    /** Extra rounds {@link #flush} gives operations that keep failing. */
    private static volatile int flushRetries = DEFAULT_FLUSH_RETRIES;
    /** What {@link #drain} measures its patience by, in ms. Only tests replace it. */
    private static volatile LongSupplier flushClock = System::currentTimeMillis;

    /**
     * Makes a queue entry and its index entry one step: the reader thread's {@link #deleteIfIdle} and the
     * server thread's {@link #enqueue} must not interleave, or a queued write loses its index entry. Map
     * work only, never I/O, so the server thread never waits on the disk here.
     */
    private static final Object QUEUE_LOCK = new Object();
    private static volatile Runnable afterIdleClaimHook;

    /** The newest operation queued for each file. */
    private static final Map<Path, Queued> PENDING = new ConcurrentHashMap<>();

    /** Operations the writer has finished, landed or failed. {@link #flush} reads it as the disk's pulse. */
    private static final AtomicLong FINISHED = new AtomicLong();

    /** While {@link #flush} runs it owns the retries, so the background ones stand down. */
    private static volatile boolean flushing;

    private static final ScheduledExecutorService WRITER = Executors.newSingleThreadScheduledExecutor(runnable -> {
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
        /** Failed attempts so far; sets the retry backoff. Writer thread only. */
        private int failures;
        private volatile boolean retryScheduled;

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
        enqueue(file, new Queued(snapshot));
    }

    /** Delete {@code file}. It reads as gone from this moment on. */
    static void delete(Path file) {
        enqueue(file, new Queued(null));
    }

    /**
     * Queue a delete of {@code file} only when nothing is queued for it: for the reader dropping a file it
     * could not read. A write queued meanwhile (a newer sweep of the same group) overwrites the bad file
     * anyway, and a delete would replace it and lose the mobs it holds.
     */
    static void deleteIfIdle(Path file) {
        Queued queued = new Queued(null);
        synchronized (QUEUE_LOCK) {
            if (PENDING.putIfAbsent(file, queued) != null) return;
            Runnable hook = afterIdleClaimHook;
            if (hook != null) hook.run();
            ContentsSnapshotIndex.remove(file);
            ContentsSnapshotReader.forget(file);
        }
        WRITER.execute(() -> run(file, queued));
    }

    private static void enqueue(Path file, Queued queued) {
        synchronized (QUEUE_LOCK) {
            PENDING.put(file, queued);
            if (queued.isDelete()) ContentsSnapshotIndex.remove(file);
            else ContentsSnapshotIndex.put(file, queued.snapshot);
            ContentsSnapshotReader.forget(file);
        }
        WRITER.execute(() -> run(file, queued));
    }

    /** Tests only: runs inside {@link #deleteIfIdle} right after it claims the file. */
    static void afterIdleClaimForTests(Runnable hook) {
        afterIdleClaimHook = hook;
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
     * The disk is failing or behind: a write has failed and is being held in memory (and retried), or
     * more than {@link #MAX_QUEUED_WRITES} are waiting. The sweep takes nothing more until this clears.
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
     * Turn every queued write that holds no pet and nothing to give back to the world into a delete.
     * For the server stopping: the next start empties this folder and keeps only the pets and what a
     * player left aboard ({@link RestedReturns}), so those files would never be read, and the delete
     * also takes any older file of the same group with it.
     *
     * @return how many writes were turned into deletes
     */
    static int dropPetlessWrites() {
        int dropped = 0;
        for (Map.Entry<Path, Queued> e : PENDING.entrySet()) {
            Queued q = e.getValue();
            if (q.isDelete() || q.snapshot.petCount() > 0 || q.snapshot.worldReturnCount() > 0) continue;
            delete(e.getKey());
            dropped++;
        }
        return dropped;
    }

    /**
     * Wait for everything queued to reach the disk, retrying what failed. For the server stopping
     * only: the next start hands back the pets in these files.
     *
     * <p>No fixed time limit: a slow disk is waited for as long as it keeps finishing operations. It
     * gives up only after {@link #noProgressLimitMs} with nothing finished, or once an operation has
     * failed {@link #flushRetries} more times; what is left is then reported as an error.</p>
     *
     * @return true when nothing is left queued
     */
    static boolean flush() {
        flushing = true;
        try {
            for (int round = 0; ; round++) {
                if (!drain()) break;               // the disk stopped answering
                if (round >= flushRetries) break;  // what still fails now, fails for good
                if (!requeueFailed()) break;       // nothing failed: everything landed
            }
        } finally {
            flushing = false;
        }
        return reportUnwritten();
    }

    /** Re-run every failed operation now. True when there was one. */
    private static boolean requeueFailed() {
        boolean any = false;
        for (Map.Entry<Path, Queued> e : PENDING.entrySet()) {
            Queued q = e.getValue();
            if (!q.failed) continue;
            q.failed = false;
            WRITER.execute(() -> run(e.getKey(), q));
            any = true;
        }
        return any;
    }

    /** Wait until the writer has done everything queued now. False when the disk stopped answering. */
    private static boolean drain() {
        Future<?> barrier = WRITER.submit(() -> {});
        long lastCount = FINISHED.get();
        long lastProgress = flushClock.getAsLong();
        long lastLog = lastProgress;
        while (true) {
            try {
                barrier.get(FLUSH_POLL_MS, TimeUnit.MILLISECONDS);
                return true;
            } catch (TimeoutException waiting) {
                // Still writing.
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                LOGGER.warn("[DungeonTrain] Contents-despawn snapshots: flush interrupted");
                return false;
            } catch (ExecutionException e) {
                LOGGER.warn("[DungeonTrain] Contents-despawn snapshots: flush failed: {}", e.toString());
                return false;
            }
            long now = flushClock.getAsLong();
            long count = FINISHED.get();
            if (count != lastCount) {
                lastCount = count;
                lastProgress = now;
            }
            if (now - lastProgress >= noProgressLimitMs) {
                LOGGER.warn("[DungeonTrain] Contents-despawn snapshots: the disk has not finished a write in {} s; giving up",
                    (now - lastProgress) / 1000);
                return false;
            }
            if (now - lastLog >= FLUSH_LOG_EVERY_MS) {
                lastLog = now;
                LOGGER.info("[DungeonTrain] Contents-despawn snapshots: waiting for {} writes ({} pets) to reach the disk",
                    queuedWrites(), queuedPets());
            }
        }
    }

    /** Log every write still queued as lost. True when there is none. */
    private static boolean reportUnwritten() {
        boolean clean = true;
        for (Map.Entry<Path, Queued> e : PENDING.entrySet()) {
            Queued q = e.getValue();
            if (q.isDelete()) {
                LOGGER.warn("[DungeonTrain] Contents-despawn snapshot {} could not be deleted", e.getKey());
                continue;
            }
            clean = false;
            LOGGER.error("[DungeonTrain] Contents-despawn snapshot {} never reached the disk: {} pets in it are lost",
                e.getKey(), q.snapshot.petCount());
        }
        return clean;
    }

    private static int queuedWrites() {
        int n = 0;
        for (Queued q : PENDING.values()) if (!q.isDelete()) n++;
        return n;
    }

    private static int queuedPets() {
        int n = 0;
        for (Queued q : PENDING.values()) if (!q.isDelete()) n += q.snapshot.petCount();
        return n;
    }

    /** Forget everything still queued. For a server that has stopped, after {@link #flush}. */
    static void forgetSession() {
        int left = PENDING.size();
        PENDING.clear();
        ContentsSnapshotIndex.clear();
        ContentsSnapshotReader.clear();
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

    /** Tests only: shorten (or lengthen) the retry backoff and the flush's patience. */
    static void setTimingsForTests(long retryBase, long retryMax, long noProgressLimit, int retries) {
        retryBaseMs = retryBase;
        retryMaxMs = retryMax;
        noProgressLimitMs = noProgressLimit;
        flushRetries = retries;
    }

    /** Tests only: the clock the flush's patience runs on, so a test is not at the mercy of a slow machine. */
    static void setFlushClockForTests(LongSupplier clock) {
        flushClock = clock;
    }

    /** Tests only: back to the shipped timings and the system clock. */
    static void resetTimingsForTests() {
        setFlushClockForTests(System::currentTimeMillis);
        setTimingsForTests(DEFAULT_RETRY_BASE_MS, DEFAULT_RETRY_MAX_MS, DEFAULT_NO_PROGRESS_LIMIT_MS, DEFAULT_FLUSH_RETRIES);
    }

    private static void run(Path file, Queued queued) {
        // A newer operation for this file is queued behind us, and it decides what the file holds.
        if (PENDING.get(file) != queued) return;
        long started = System.nanoTime();
        try {
            if (queued.isDelete()) {
                Files.deleteIfExists(file);
                Files.deleteIfExists(tmpFor(file));
            } else {
                diskHook.beforeWrite(file);
                writeFile(file, queued.snapshot.toNbt());
            }
            queued.failed = false;
            PENDING.remove(file, queued);
            if (queued.failures > 0) {
                LOGGER.info("[DungeonTrain] Contents-despawn snapshot {} {} after {} failed attempts",
                    file.getFileName(), queued.isDelete() ? "deleted" : "written", queued.failures);
            } else {
                LOGGER.debug("[despawn] snapshot {} {} in {} ms", file.getFileName(),
                    queued.isDelete() ? "deleted" : "written", ms(System.nanoTime() - started));
            }
        } catch (Throwable t) {
            // Held in memory: the mobs come back from here on approach, and a failed delete keeps the
            // group reading as gone. Never let one failure take the writer's thread, or everything
            // queued behind it, down.
            queued.failed = true;
            queued.failures++;
            if (queued.failures == 1) {
                LOGGER.warn("[DungeonTrain] Failed to {} contents-despawn snapshot {} — holding it in memory and retrying: {}",
                    queued.isDelete() ? "delete" : "write", file, t.toString());
            } else {
                LOGGER.debug("[despawn] snapshot {} attempt {} failed: {}", file.getFileName(), queued.failures, t.toString());
            }
            scheduleRetry(file, queued);
        } finally {
            FINISHED.incrementAndGet();
        }
    }

    /** Try a failed operation again later, backing off; never by sleeping on the writer thread. */
    private static void scheduleRetry(Path file, Queued queued) {
        if (flushing || queued.retryScheduled) return;
        queued.retryScheduled = true;
        long delay = retryDelayMs(queued.failures, retryBaseMs, retryMaxMs);
        WRITER.schedule(() -> {
            queued.retryScheduled = false;
            // flush() may have retried it already, or something newer superseded it.
            if (queued.failed && !flushing) run(file, queued);
        }, delay, TimeUnit.MILLISECONDS);
    }

    /** Base, doubled per failure after the first, capped at {@code max}. */
    static long retryDelayMs(int failures, long base, long max) {
        int doublings = Math.max(0, Math.min(failures - 1, 20));
        return Math.min(max, base << doublings);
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

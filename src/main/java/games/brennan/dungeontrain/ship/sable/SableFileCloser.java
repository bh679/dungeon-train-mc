package games.brennan.dungeontrain.ship.sable;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

/**
 * Sable's storage file work that an autosave does not wait for: closing empty files (#3391) and the
 * file writes themselves.
 *
 * <h2>Why</h2>
 * <p>Every Sable save ends in {@code SubLevelStorage.pruneCache()}, which closes each empty storage file,
 * and {@code SubLevelStorageFile.close()} always syncs the file to disk first. On a slow disk each sync is
 * 75 to 280 ms, so an autosave froze the server for 1 to 2 s (player logs of 9 to 16 Dec 2026).</p>
 *
 * <h2>What</h2>
 * <p>The server thread still does everything that changes the file. Only the sync and the channel close,
 * which write nothing new, come here. So a file opened again while its old channel waits here is
 * safe: the new channel already sees every byte, and the old one never touches them.</p>
 *
 * <h2>Writes</h2>
 * <p>On a slow disk a plain write into the OS cache can itself block for seconds
 * ({@code FileDispatcherImpl.pwrite0} in player stall dumps of 16 to 24 Dec 2026). {@link #submitWrite}
 * takes a copy of the bytes and writes them here, in the order Sable made them. Everything else that
 * touches a storage file (a read, an open, a close, a delete) first waits for that file's own queued
 * work ({@link #drain(String)}), and a flush save waits for all of it ({@link #drain()}), so nothing
 * ever sees a file with writes still waiting. Waiting per file matters: Sable reopens a file or two
 * in most saves of a moving train, and waiting for every file there would put the whole queue back on
 * the server thread. See {@code mixin/SubLevelStorageFileAsyncWriteMixin}.</p>
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>One close runs at a time, in submit order, and every one runs (unlike
 *       {@code world/LevelDataWriter}, where a newer write replaces a waiting one).</li>
 *   <li>At most {@code capacity} files wait, so open files can't pile up. Past that {@link #submit}
 *       refuses and the caller closes the file itself.</li>
 *   <li>A flush save and {@code SubLevelStorage.close()} call {@link #drain} first, so Save &amp; Quit, a
 *       server stop and {@code /save-all flush} still end with everything on disk.</li>
 * </ul>
 *
 * <p>The worker is not a daemon and lives only while there is something to close: a JVM that exits
 * normally waits for it, and an idle closer never keeps the JVM alive.</p>
 */
public final class SableFileCloser {

    /** One half of a close; may throw like the channel call it wraps. */
    @FunctionalInterface
    public interface IoStep {
        void run() throws IOException;
    }

    /** {@code close} is null for a write; {@code bytes} is 0 for a close. */
    private record PendingClose(String name, IoStep sync, IoStep close, int bytes) {}

    private static final Logger LOGGER = LoggerFactory.getLogger("DungeonTrain/SableSave");

    /** {@code -Ddungeontrain.sable.asyncPrune=false} closes every file on the server thread again. */
    public static final String ASYNC_PROPERTY = "dungeontrain.sable.asyncPrune";

    /** {@code -Ddungeontrain.sable.asyncWrite=false} writes every file on the server thread again. */
    public static final String ASYNC_WRITE_PROPERTY = "dungeontrain.sable.asyncWrite";

    /** Sable's own cache cap ({@code SubLevelStorage.MAX_CACHE_SIZE}). */
    static final int MAX_PENDING = 128;

    /** Most bytes of copied writes that may wait; past it the caller drains and writes in place. */
    static final long MAX_PENDING_BYTES = 64L * 1024 * 1024;

    /** A wait in {@link #drain} at least this long logs at WARN. */
    private static final long SLOW_DRAIN_LOG_MS = 1_000L;

    private static final SableFileCloser SHARED =
        new SableFileCloser("DT-SableClose-IO", MAX_PENDING, MAX_PENDING_BYTES);

    private static final boolean ENABLED = !"false".equalsIgnoreCase(System.getProperty(ASYNC_PROPERTY));

    private static final boolean WRITES_ENABLED =
        !"false".equalsIgnoreCase(System.getProperty(ASYNC_WRITE_PROPERTY));

    private final Object lock = new Object();
    private final String threadName;
    private final int capacity;
    private final long byteCapacity;
    /** Closes and writes waiting their turn. Guarded by {@link #lock}. */
    private final Deque<PendingClose> queue = new ArrayDeque<>();
    /** Closes in {@link #queue}. Guarded by {@link #lock}. */
    private int queuedCloses;
    /** Bytes of the writes in {@link #queue} and of the one being written. Guarded by {@link #lock}. */
    private long queuedBytes;
    /** How many queued or running steps each name has; no entry at zero. Guarded by {@link #lock}. */
    private final Map<String, Integer> pendingByName = new HashMap<>();
    /** A worker thread exists and has not yet decided to exit. Guarded by {@link #lock}. */
    private boolean working;
    /** The worker thread, while there is one. Guarded by {@link #lock}. */
    private Thread worker;

    SableFileCloser(String threadName, int capacity) {
        this(threadName, capacity, MAX_PENDING_BYTES);
    }

    SableFileCloser(String threadName, int capacity, long byteCapacity) {
        this.threadName = threadName;
        this.capacity = capacity;
        this.byteCapacity = byteCapacity;
    }

    /** The one closer the game uses, for every dimension. */
    public static SableFileCloser shared() {
        return SHARED;
    }

    public static boolean isEnabled() {
        return ENABLED;
    }

    /** Whether autosave writes may be queued ({@link #ASYNC_WRITE_PROPERTY}). */
    public static boolean writesEnabled() {
        return WRITES_ENABLED;
    }

    /**
     * Queues {@code sync} then {@code close} and returns at once. {@code close} runs even when
     * {@code sync} fails; either failure is logged with {@code name}.
     *
     * @return false, having queued nothing, when {@code capacity} files are already
     *         waiting or no thread could be started; the caller then closes the file itself
     */
    public boolean submit(String name, IoStep sync, IoStep close) {
        if (sync == null || close == null) throw new IllegalArgumentException("sync and close are required");
        synchronized (lock) {
            if (queuedCloses >= capacity) return false;
            if (!startWorker(name)) return false;
            queue.add(new PendingClose(name, sync, close, 0));
            pendingByName.merge(name, 1, Integer::sum);
            queuedCloses++;
            return true;
        }
    }

    /**
     * Queues one file write of {@code bytes} bytes behind everything already queued and returns at once.
     * A failure is logged with {@code name}; the steps after it still run.
     *
     * @return false, having queued nothing, when the waiting writes would pass the byte cap or no
     *         thread could be started; the caller then {@link #drain}s and writes in place
     */
    public boolean submitWrite(String name, int bytes, IoStep write) {
        if (write == null) throw new IllegalArgumentException("write is required");
        if (bytes < 0) throw new IllegalArgumentException("bytes < 0");
        synchronized (lock) {
            if (queuedBytes + bytes > byteCapacity) return false;
            if (!startWorker(name)) return false;
            queue.add(new PendingClose(name, write, null, bytes));
            pendingByName.merge(name, 1, Integer::sum);
            queuedBytes += bytes;
            return true;
        }
    }

    /** Caller holds {@link #lock}. */
    private boolean startWorker(String name) {
        if (working) return true;
        try {
            Thread thread = new Thread(this::work, threadName);
            thread.setDaemon(false);
            thread.start();
            worker = thread;
        } catch (OutOfMemoryError e) { // "unable to create native thread"
            LOGGER.error("[DT-SableSave] no background thread; {} runs on the calling thread", name, e);
            return false;
        }
        working = true;
        return true;
    }

    /**
     * Blocks until every queued write and close is done. Returns at once on the worker thread itself,
     * whose own steps are by definition behind everything queued before them.
     *
     * @return false if the wait was interrupted (the interrupt flag is set again)
     */
    public boolean drain() {
        long start = System.nanoTime();
        int waitedFor;
        synchronized (lock) {
            if (!working || Thread.currentThread() == worker) return true;
            waitedFor = queue.size();
            while (working) {
                try {
                    lock.wait();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }
        long ms = (System.nanoTime() - start) / 1_000_000L;
        String message = "[DT-SableSave] waited {} ms for background writes and closes ({} were still queued)";
        if (ms >= SLOW_DRAIN_LOG_MS) LOGGER.warn(message, ms, waitedFor);
        else LOGGER.debug(message, ms, waitedFor);
        return true;
    }

    /**
     * Blocks until nothing queued under {@code name} is left, whatever else still waits. Returns at once
     * on the worker thread itself.
     *
     * @return false if the wait was interrupted (the interrupt flag is set again)
     */
    public boolean drain(String name) {
        synchronized (lock) {
            if (Thread.currentThread() == worker) return true;
            while (pendingByName.containsKey(name)) {
                try {
                    lock.wait();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }
        return true;
    }

    /** True while a close is queued or in progress. */
    public boolean isBusy() {
        synchronized (lock) {
            return working;
        }
    }

    private void work() {
        long start = System.nanoTime();
        int closed = 0;
        int written = 0;
        long bytes = 0;
        while (true) {
            PendingClose next;
            synchronized (lock) {
                next = queue.poll();
                if (next == null) {
                    working = false;
                    worker = null;
                    lock.notifyAll();
                    break;
                }
                if (next.close() != null) queuedCloses--;
            }
            finish(next);
            synchronized (lock) {
                // A write's copy is held until it is on its way to the disk, so it counts until then.
                queuedBytes -= next.bytes();
                if (pendingByName.merge(next.name(), -1, Integer::sum) == 0) {
                    pendingByName.remove(next.name());
                    lock.notifyAll();
                }
            }
            if (next.close() == null) {
                written++;
                bytes += next.bytes();
            } else {
                closed++;
            }
        }
        LOGGER.debug("[DT-SableSave] off the server thread in {} ms: {} writes ({} bytes), {} empty files closed",
            (System.nanoTime() - start) / 1_000_000L, written, bytes, closed);
    }

    private static void finish(PendingClose pending) {
        try {
            pending.sync().run();
        } catch (Throwable t) {
            LOGGER.error("[DT-SableSave] background {} failed for {}",
                pending.close() == null ? "write" : "sync", pending.name(), t);
        }
        if (pending.close() == null) return;
        try {
            pending.close().run();
        } catch (Throwable t) {
            LOGGER.error("[DT-SableSave] background close failed for {}", pending.name(), t);
        }
    }
}

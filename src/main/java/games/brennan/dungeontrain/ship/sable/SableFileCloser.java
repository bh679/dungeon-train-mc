package games.brennan.dungeontrain.ship.sable;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Finishes closing Sable's empty storage files off the server thread during an autosave.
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

    private record PendingClose(String name, IoStep sync, IoStep close) {}

    private static final Logger LOGGER = LoggerFactory.getLogger("DungeonTrain/SableSave");

    /** {@code -Ddungeontrain.sable.asyncPrune=false} closes every file on the server thread again. */
    public static final String ASYNC_PROPERTY = "dungeontrain.sable.asyncPrune";

    /** Sable's own cache cap ({@code SubLevelStorage.MAX_CACHE_SIZE}). */
    static final int MAX_PENDING = 128;

    /** A wait in {@link #drain} at least this long logs at WARN. */
    private static final long SLOW_DRAIN_LOG_MS = 1_000L;

    private static final SableFileCloser SHARED = new SableFileCloser("DT-SableClose-IO", MAX_PENDING);

    private static final boolean ENABLED = !"false".equalsIgnoreCase(System.getProperty(ASYNC_PROPERTY));

    private final Object lock = new Object();
    private final String threadName;
    private final int capacity;
    /** Closes waiting their turn. Guarded by {@link #lock}. */
    private final Deque<PendingClose> queue = new ArrayDeque<>();
    /** A worker thread exists and has not yet decided to exit. Guarded by {@link #lock}. */
    private boolean working;

    SableFileCloser(String threadName, int capacity) {
        this.threadName = threadName;
        this.capacity = capacity;
    }

    /** The one closer the game uses, for every dimension. */
    public static SableFileCloser shared() {
        return SHARED;
    }

    public static boolean isEnabled() {
        return ENABLED;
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
            if (queue.size() >= capacity) return false;
            if (!working) {
                try {
                    Thread thread = new Thread(this::work, threadName);
                    thread.setDaemon(false);
                    thread.start();
                } catch (OutOfMemoryError e) { // "unable to create native thread"
                    LOGGER.error("[DT-SableSave] no background thread; {} closes on the calling thread", name, e);
                    return false;
                }
                working = true;
            }
            queue.add(new PendingClose(name, sync, close));
            return true;
        }
    }

    /**
     * Blocks until every queued file is synced and closed.
     *
     * @return false if the wait was interrupted (the interrupt flag is set again)
     */
    public boolean drain() {
        long start = System.nanoTime();
        int waitedFor;
        synchronized (lock) {
            if (!working) return true;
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
        String message = "[DT-SableSave] waited {} ms for background closes ({} were still queued)";
        if (ms >= SLOW_DRAIN_LOG_MS) LOGGER.warn(message, ms, waitedFor);
        else LOGGER.debug(message, ms, waitedFor);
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
        while (true) {
            PendingClose next;
            synchronized (lock) {
                next = queue.poll();
                if (next == null) {
                    working = false;
                    lock.notifyAll();
                    break;
                }
            }
            finish(next);
            closed++;
        }
        LOGGER.debug("[DT-SableSave] {} empty files closed off the server thread in {} ms",
            closed, (System.nanoTime() - start) / 1_000_000L);
    }

    private static void finish(PendingClose pending) {
        try {
            pending.sync().run();
        } catch (Throwable t) {
            LOGGER.error("[DT-SableSave] background sync failed for {}", pending.name(), t);
        }
        try {
            pending.close().run();
        } catch (Throwable t) {
            LOGGER.error("[DT-SableSave] background close failed for {}", pending.name(), t);
        }
    }
}

package games.brennan.dungeontrain.world;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Writes {@code level.dat} off the server thread during the periodic autosave.
 *
 * <h2>Why</h2>
 * <p>Vanilla writes {@code level.dat} at the end of every save, on the server thread, through
 * {@code NbtIo.writeCompressed(tag, path)}, which opens the file with {@code SYNC}: every buffer of the
 * write waits for the disk. On a slow or busy disk that is a freeze of seconds every autosave (27 stalls
 * from 7 players in the lag reports of 25 Nov to 9 Dec 2026).</p>
 *
 * <h2>What</h2>
 * <p>The autosave still builds the data on the server thread, then hands vanilla's own write (temp file,
 * synced write, swap into place) to {@link #submit}. The bytes and the crash safety are vanilla's,
 * unchanged; only the thread differs. See {@code mixin/LevelStorageAccessAsyncLevelDataMixin}.</p>
 *
 * <h2>Ordering</h2>
 * <ul>
 *   <li>One write runs at a time, in submit order.</li>
 *   <li>A write still waiting when a newer one arrives is dropped: the newer data replaces it.</li>
 *   <li>Every write that is <b>not</b> the periodic autosave (Save and Quit, server stop,
 *       {@code /save-all}, the pause save, the market and nap saves) calls {@link #drain} first and then
 *       writes on its own thread, so an older queued copy can never land after it.</li>
 * </ul>
 *
 * <p>The worker is not a daemon and lives only while there is something to write: a JVM that exits
 * normally waits for the write in progress, and an idle writer never keeps the JVM alive.</p>
 */
public final class LevelDataWriter {

    private static final Logger LOGGER = LoggerFactory.getLogger("DungeonTrain/AutoSave");

    /** {@code -Ddungeontrain.levelData.async=false} keeps every {@code level.dat} write on the server thread. */
    public static final String ASYNC_PROPERTY = "dungeontrain.levelData.async";

    /** A background write at least this long logs at WARN; shorter ones go to {@code debug.log}. */
    static final long SLOW_WRITE_LOG_MS = 1_000L;

    private static final LevelDataWriter SHARED = new LevelDataWriter("DT-LevelData-IO");

    private static volatile boolean enabled = !"false".equalsIgnoreCase(System.getProperty(ASYNC_PROPERTY));

    private final Object lock = new Object();
    private final String threadName;
    /** The write waiting its turn, or null. Guarded by {@link #lock}. */
    private Runnable queued;
    /** A worker thread exists and has not yet decided to exit. Guarded by {@link #lock}. */
    private boolean working;
    private long written;
    private long replaced;
    private volatile long lastWriteMs = -1;

    LevelDataWriter(String threadName) {
        this.threadName = threadName;
    }

    /** The one writer the game uses. */
    public static LevelDataWriter shared() {
        return SHARED;
    }

    public static boolean isEnabled() {
        return enabled;
    }

    /** {@code /dungeontrain debug chunk-saves leveldata on|off}, for measuring with and without it. */
    public static void setEnabled(boolean value) {
        enabled = value;
    }

    /**
     * Queues {@code write} and returns at once. A write queued earlier that has not started is dropped.
     * A write that throws is logged and the writer carries on.
     */
    public void submit(Runnable write) {
        if (write == null) throw new IllegalArgumentException("write is null");
        synchronized (lock) {
            if (queued != null) replaced++;
            queued = write;
            if (!working) {
                working = true;
                Thread thread = new Thread(this::work, threadName);
                thread.setDaemon(false);
                thread.start();
            }
        }
    }

    /**
     * Blocks until nothing is queued and nothing is being written. Call before any write or read of
     * {@code level.dat} made outside this writer.
     *
     * @return false if the wait was interrupted (the interrupt flag is set again)
     */
    public boolean drain() {
        synchronized (lock) {
            while (working) {
                try {
                    lock.wait();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            return true;
        }
    }

    /** True while a write is queued or in progress. */
    public boolean isBusy() {
        synchronized (lock) {
            return working;
        }
    }

    /** Milliseconds the last finished background write took, or -1 if none has finished. */
    public long lastWriteMs() {
        return lastWriteMs;
    }

    /** One line for {@code /dungeontrain debug chunk-saves}. */
    public String summary() {
        synchronized (lock) {
            return "level.dat writer " + (enabled ? "on" : "off") + ": wrote " + written + ", replaced " + replaced
                + ", last " + lastWriteMs + " ms" + (working ? " (busy)" : "");
        }
    }

    private void work() {
        while (true) {
            Runnable next;
            synchronized (lock) {
                next = queued;
                queued = null;
                if (next == null) {
                    working = false;
                    lock.notifyAll();
                    return;
                }
            }
            long start = System.nanoTime();
            try {
                next.run();
            } catch (Throwable t) {
                // Vanilla's own write catches and logs its I/O errors; this is for anything else.
                LOGGER.error("[DT-AutoSave] level.dat background write failed", t);
            }
            long ms = (System.nanoTime() - start) / 1_000_000L;
            lastWriteMs = ms;
            synchronized (lock) {
                written++;
            }
            String line = "[DT-AutoSave] level.dat written off the server thread in " + ms + " ms";
            if (ms >= SLOW_WRITE_LOG_MS) LOGGER.warn(line);
            else LOGGER.debug(line);
        }
    }
}

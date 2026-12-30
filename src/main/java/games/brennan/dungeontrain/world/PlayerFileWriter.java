package games.brennan.dungeontrain.world;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Writes the files an autosave keeps per player off the server thread: stats, advancements, and a
 * singleplayer owner's {@code playerdata} file.
 *
 * <h2>Why</h2>
 * <p>On a slow disk any one of these held the server thread for most of a second (player logs of 27 Dec 2026:
 * 792 and 977 ms of a 1 s autosave, one caught in the stats file and one in the player file).</p>
 *
 * <h2>What may be written here</h2>
 * <p>Only what is not the last word on an item. Stats and advancements hold none, and a singleplayer owner is
 * read back from {@code level.dat}, not from their {@code playerdata} file. A guest's or a dedicated server
 * player's {@code playerdata} file <b>is</b> what they are read back from, so it stays on the server thread.</p>
 *
 * <h2>Ordering</h2>
 * <ul>
 *   <li>One write runs at a time.</li>
 *   <li>A write still waiting when a newer one for the same file arrives is dropped: the newer one replaces it.</li>
 *   <li>Every write or read of such a file made outside this class calls {@link #drain(Path)} first, so an
 *       older queued copy can never land after a newer one.</li>
 * </ul>
 *
 * <p>As in {@link LevelDataWriter} the worker is not a daemon and lives only while there is something to
 * write, so a JVM that exits normally finishes the queue.</p>
 */
public final class PlayerFileWriter {

    private static final Logger LOGGER = LoggerFactory.getLogger("DungeonTrain/AutoSave");

    /** {@code -Ddungeontrain.autosave.background=false} keeps these writes and the disk space check in place. */
    public static final String PROPERTY = "dungeontrain.autosave.background";

    private static final boolean ENABLED = !"false".equalsIgnoreCase(System.getProperty(PROPERTY));

    private static final PlayerFileWriter SHARED = new PlayerFileWriter("DT-PlayerFiles-IO");

    /** Disk work that may fail. */
    @FunctionalInterface
    public interface Write {
        void run() throws IOException;
    }

    /** Inside {@link #deferringRecords}. Server thread only. */
    private static boolean recordsDeferred;

    private final Object lock = new Object();
    private final String threadName;
    /** Writes waiting their turn, oldest first. Guarded by {@link #lock}. */
    private final Map<Path, Write> queued = new LinkedHashMap<>();
    /** The file being written, or null. Guarded by {@link #lock}. */
    private Path writing;
    /** A worker thread exists and has not yet decided to exit. Guarded by {@link #lock}. */
    private boolean working;
    private volatile long lastWriteMs = -1;

    PlayerFileWriter(String threadName) {
        this.threadName = threadName;
    }

    /** The one writer the game uses. */
    public static PlayerFileWriter shared() {
        return SHARED;
    }

    public static boolean isEnabled() {
        return ENABLED;
    }

    /** Whether a stats or advancements file saved now goes to the background. Server thread only. */
    public static boolean defersRecords() {
        return ENABLED && (AutosaveStats.inAutosave() || recordsDeferred);
    }

    /** Whether a {@code playerdata} file saved now goes to the background. Server thread only. */
    public static boolean defersPlayerFile(boolean singleplayerOwner) {
        return ENABLED && singleplayerOwner && AutosaveStats.inAutosave();
    }

    /**
     * Run {@code save} with the stats and advancements files it writes going to the background; everything
     * else it writes is on disk when this returns, as before. Server thread only.
     */
    public static void deferringRecords(Runnable save) {
        boolean before = recordsDeferred;
        recordsDeferred = true;
        try {
            save.run();
        } finally {
            recordsDeferred = before;
        }
    }

    /** Queues {@code write} for {@code file} and returns at once, replacing one still waiting for that file. */
    public void submit(Path file, Write write) {
        if (write == null) throw new IllegalArgumentException("write is null");
        Path key = key(file);
        synchronized (lock) {
            queued.put(key, write);
            if (working) return;
            working = true;
            Thread thread = new Thread(this::work, threadName);
            thread.setDaemon(false);
            thread.start();
        }
    }

    /**
     * Blocks until nothing is queued or being written for {@code file}.
     *
     * @return false if the wait was interrupted (the interrupt flag is set again)
     */
    public boolean drain(Path file) {
        Path key = key(file);
        synchronized (lock) {
            while (queued.containsKey(key) || key.equals(writing)) {
                if (!await()) return false;
            }
            return true;
        }
    }

    /** Blocks until nothing at all is queued or being written. False if the wait was interrupted. */
    public boolean drainAll() {
        synchronized (lock) {
            while (working) {
                if (!await()) return false;
            }
            return true;
        }
    }

    /** Milliseconds the last finished background write took, or -1 if none has finished. */
    public long lastWriteMs() {
        return lastWriteMs;
    }

    private boolean await() {
        try {
            lock.wait();
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static Path key(Path file) {
        return file.toAbsolutePath().normalize();
    }

    private void work() {
        while (true) {
            Path file;
            Write write;
            synchronized (lock) {
                writing = null;
                lock.notifyAll();
                if (queued.isEmpty()) {
                    working = false;
                    return;
                }
                file = queued.keySet().iterator().next();
                write = queued.remove(file);
                writing = file;
            }
            run(file, write);
        }
    }

    private void run(Path file, Write write) {
        long start = System.nanoTime();
        try {
            write.run();
        } catch (Throwable t) {
            // As vanilla does for these files: say so and carry on, the next save tries again.
            LOGGER.error("[DT-AutoSave] background write of {} failed", file.getFileName(), t);
        }
        long ms = (System.nanoTime() - start) / 1_000_000L;
        lastWriteMs = ms;
        String kind = file.getParent() == null ? "player" : String.valueOf(file.getParent().getFileName());
        if (ms >= AutosaveStats.SLOW_AUTOSAVE_LOG_MS) {
            LOGGER.warn("[DT-AutoSave] {} file written off the server thread in {} ms", kind, ms);
        } else {
            LOGGER.debug("[DT-AutoSave] {} file written off the server thread in {} ms", kind, ms);
        }
    }
}

package games.brennan.dungeontrain.world;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/**
 * Asks how much disk space is left without the server thread waiting for the answer.
 *
 * <p>Vanilla asks at the end of every singleplayer save. On Windows the question goes to the drive itself,
 * and on a busy one it took 0.8 to 1.5 s: three of the six autosave freezes in the player logs of
 * 27 Dec 2026, each while {@code level.dat} was being written in the background.</p>
 *
 * <p>One question at a time: a save that ends while one is still open does not ask again.</p>
 */
public final class LowDiskCheck {

    private static final Logger LOGGER = LoggerFactory.getLogger("DungeonTrain/AutoSave");

    private static final LowDiskCheck SHARED = new LowDiskCheck(task -> {
        Thread thread = new Thread(task, "DT-DiskSpace");
        // Only a question: it must never keep the game from closing.
        thread.setDaemon(true);
        thread.start();
    });

    private final Executor executor;
    private final AtomicBoolean asking = new AtomicBoolean();
    private volatile long lastMs = -1;

    LowDiskCheck(Executor executor) {
        this.executor = executor;
    }

    public static LowDiskCheck shared() {
        return SHARED;
    }

    /** Runs {@code isLow} in the background, then {@code warn} there too if it says yes. */
    public void ask(BooleanSupplier isLow, Runnable warn) {
        if (!asking.compareAndSet(false, true)) return;
        try {
            executor.execute(() -> answer(isLow, warn));
        } catch (RuntimeException | Error e) {
            asking.set(false);
            throw e;
        }
    }

    /** Milliseconds the last finished check took, or -1 if none has finished. */
    public long lastMs() {
        return lastMs;
    }

    private void answer(BooleanSupplier isLow, Runnable warn) {
        long start = System.nanoTime();
        try {
            if (isLow.getAsBoolean()) warn.run();
        } catch (RuntimeException e) {
            LOGGER.warn("[DT-AutoSave] disk space check failed", e);
        } finally {
            lastMs = (System.nanoTime() - start) / 1_000_000L;
            asking.set(false);
        }
    }
}

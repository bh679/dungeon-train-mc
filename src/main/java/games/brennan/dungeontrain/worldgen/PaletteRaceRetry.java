package games.brennan.dungeontrain.worldgen;

import net.minecraft.world.level.chunk.MissingPaletteEntryException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Reads a block again when the first read caught its chunk section halfway through a write.
 *
 * <p>Minecraft reads a section without a lock ({@code PalettedContainer.get}), and a write that
 * brings a new kind of block into a section grows its {@code LinearPalette} in place: the palette
 * entry, the palette size and the cell are three plain stores. A reader on another thread can see
 * the cell before the larger size and throws {@link MissingPaletteEntryException}. In the light
 * engine that is fatal: the light task fails, the server crashes and then hangs in shutdown
 * (spheres stretch, 2026-12-24). Locked writes do not help, because the reader never locks.</p>
 *
 * <p>The write finishes within nanoseconds, so the cure is to read again: a two-thread probe on an
 * M2 Max saw the error 3 to 5 times per 20,000 to 40,000 rewritten sections, and the first re-read
 * succeeded every time. The retry is bounded so a section that is really corrupt still surfaces
 * with its original error.</p>
 *
 * <p>Used by {@code LightEngineStateRetryMixin}. It covers every writer at once: the band carves
 * that rewrite a chunk as it becomes full ({@code WorldSpheresEvents}, {@code WorldChuncksEvents},
 * {@code BedrockFloorEvents}) cannot wait for their neighbours to finish lighting the way
 * {@code WorldUpsideDownEvents#neighboursFull} does.</p>
 */
public final class PaletteRaceRetry {

    private static final Logger LOGGER = LoggerFactory.getLogger(PaletteRaceRetry.class);

    /** Re-reads before giving up. One has always been enough; the rest is headroom on a loaded machine. */
    public static final int MAX_TRIES = 100;

    /** How deep the cause chain is searched ({@code LevelChunk.getBlockState} wraps the error once). */
    private static final int MAX_CAUSE_DEPTH = 4;

    private static final AtomicLong RECOVERED = new AtomicLong();

    private PaletteRaceRetry() {}

    /**
     * Call after {@code read} threw {@code first}. Returns the value of the first re-read that
     * succeeds. Rethrows {@code first} if it is not the half-written read, or if {@link #MAX_TRIES}
     * re-reads all hit it; an unrelated error from a re-read is thrown as is.
     */
    public static <T> T reread(Supplier<T> read, RuntimeException first) {
        if (!isHalfWrittenRead(first)) throw first;
        for (int attempt = 1; attempt <= MAX_TRIES; attempt++) {
            Thread.onSpinWait();
            try {
                T value = read.get();
                noteRecovered(attempt);
                return value;
            } catch (RuntimeException again) {
                if (!isHalfWrittenRead(again)) throw again;
            }
        }
        throw first;
    }

    /** True when {@code error} is, or was caused by, a {@link MissingPaletteEntryException}. */
    public static boolean isHalfWrittenRead(Throwable error) {
        Throwable cause = error;
        for (int depth = 0; cause != null && depth < MAX_CAUSE_DEPTH; depth++) {
            if (cause instanceof MissingPaletteEntryException) return true;
            cause = cause.getCause();
        }
        return false;
    }

    /** How many reads this JVM has recovered. */
    public static long recoveredCount() {
        return RECOVERED.get();
    }

    /** Logs the 1st, 2nd, 4th, 8th... recovery, so a log shows how often it happens without flooding. */
    private static void noteRecovered(int attempt) {
        long total = RECOVERED.incrementAndGet();
        if (Long.bitCount(total) == 1) {
            LOGGER.warn("[DungeonTrain] Light read caught a chunk section mid-write; read again (try {}). "
                    + "Recovered {} time(s) this session.", attempt, total);
        }
    }
}

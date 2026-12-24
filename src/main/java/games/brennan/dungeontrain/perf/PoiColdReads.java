package games.brennan.dungeontrain.perf;

import games.brennan.dungeontrain.util.AsyncPerfLog;
import games.brennan.dungeontrain.util.DtLogging;
import games.brennan.dungeontrain.world.PoiColumnPrefetch;
import net.minecraft.world.level.ChunkPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Counts the POI column reads the server thread still had to wait for, and writes them as one
 * {@code [poi.cold]} debug line per window. With {@link PoiColumnPrefetch} in place the count should
 * stay at zero; a line here names the worst chunk and the callers that got ahead of the read-ahead.
 *
 * <p>Pure observation. Every caller is the server thread (the only thread that reads columns).</p>
 */
public final class PoiColdReads {

    private static final Logger PERF_LOGGER = LoggerFactory.getLogger(DtLogging.PERF);
    private static final long WINDOW_NANOS = 2_000_000_000L;
    /** A read at least this slow also records who asked for it. */
    private static final long CALLER_THRESHOLD_NANOS = 20_000_000L;

    private static long windowStart = System.nanoTime();
    private static int reads;
    private static long totalNanos;
    private static long worstNanos;
    private static long worstChunk;
    /** Who asked for the slow reads of this window, and how often. Small: a handful of call sites exist. */
    private static final Map<String, Integer> SLOW_CALLERS = new LinkedHashMap<>();

    private PoiColdReads() {}

    /** One column read that the server thread waited {@code nanos} for. */
    public static void record(ChunkPos pos, long nanos) {
        reads++;
        totalNanos += nanos;
        if (nanos >= worstNanos) {
            worstNanos = nanos;
            worstChunk = pos.toLong();
        }
        if (nanos >= CALLER_THRESHOLD_NANOS) SLOW_CALLERS.merge(caller(), 1, Integer::sum);
        flushIfDue();
    }

    /** Writes the window's line once it is over. Called on each read and from the level tick. */
    public static void flushIfDue() {
        long now = System.nanoTime();
        if (now - windowStart < WINDOW_NANOS) return;
        long installed = PoiColumnPrefetch.drainInstalled();
        if (reads > 0) {
            AsyncPerfLog.debug(PERF_LOGGER, "[poi.cold] reads={} totalMs={} maxMs={} worst={},{} slowCallers={} readAhead={}",
                reads, ms(totalNanos), ms(worstNanos), ChunkPos.getX(worstChunk), ChunkPos.getZ(worstChunk),
                SLOW_CALLERS.isEmpty() ? "-" : SLOW_CALLERS.toString(), installed);
        }
        windowStart = now;
        reads = 0;
        totalNanos = 0;
        worstNanos = 0;
        SLOW_CALLERS.clear();
    }

    private static String ms(long nanos) {
        return String.format(Locale.ROOT, "%.1f", nanos / 1_000_000.0);
    }

    /** The first frame outside the storage classes: what wanted the column. */
    private static String caller() {
        return StackWalker.getInstance().walk(frames -> frames
            .filter(f -> {
                String c = f.getClassName();
                return !c.startsWith("games.brennan.dungeontrain.perf.")
                    && !c.contains("SectionStorage") && !c.contains("PoiManager")
                    && !c.startsWith("java.") && !c.startsWith("com.llamalad7.");
            })
            .findFirst()
            .map(f -> {
                String c = f.getClassName();
                return c.substring(c.lastIndexOf('.') + 1) + "." + f.getMethodName();
            })
            .orElse("?"));
    }
}

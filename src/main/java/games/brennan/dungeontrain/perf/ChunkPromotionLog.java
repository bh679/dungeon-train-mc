package games.brennan.dungeontrain.perf;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.event.ResumeWatchdog;
import games.brennan.dungeontrain.perf.ChunkPromotionTally.Totals;
import games.brennan.dungeontrain.perf.ChunkPromotionTally.Work;
import games.brennan.dungeontrain.util.RollingDumpWindow;
import games.brennan.dungeontrain.world.InertFluidSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.slf4j.Logger;

import java.util.Locale;

/**
 * Writes one {@code [DT-ChunkPromotion]} line to {@code latest.log} when starting new chunks was
 * slow: which chunk was worst, how many there were, and what work they did.
 *
 * <p>The stall watchdog can only say the server was inside {@code postProcessGeneration} at one
 * moment. It cannot say whether one chunk was slow or many ran together, and the two need
 * different fixes. Field reference: {@code scripts/perf/README.md}.</p>
 *
 * <p>Pure observation. Server thread only.</p>
 */
public final class ChunkPromotionLog {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** At most this many lines in any rolling hour. */
    private static final int MAX_LINES = 20;

    private static final ChunkPromotionTally TALLY = new ChunkPromotionTally();
    private static final RollingDumpWindow LINES = new RollingDumpWindow(MAX_LINES);
    private static long shapeUpdates;

    private ChunkPromotionLog() {}

    public static void begin() {
        TALLY.begin(System.nanoTime(), work());
    }

    public static void end(LevelChunk chunk) {
        TALLY.end(System.nanoTime(), work(), chunk.getPos().toLong(),
            chunk.getLevel().dimension().location().toString());
    }

    /** A marked block that is not a liquid is about to be refitted to its neighbours. */
    public static void onShapeUpdate() {
        shapeUpdates++;
    }

    static void onLoopEnd() {
        Totals totals = TALLY.takeLoop();
        if (!totals.isSlow()) return;
        long now = System.currentTimeMillis();
        if (LINES.countWithin(now) >= MAX_LINES) return;
        LINES.record(now);
        LOGGER.info(format(totals, ResumeWatchdog.isPaused()));
    }

    private static Work work() {
        return new Work(InertFluidSource.TICKED.get(), InertFluidSource.SKIPPED.get(), shapeUpdates);
    }

    /** Package-private, unit-tested. */
    static String format(Totals t, boolean paused) {
        return String.format(Locale.ROOT,
            "[DT-ChunkPromotion] chunks=%d nested=%d totalMs=%.1f fluidTicked=%d fluidSkipped=%d shapeUpdates=%d"
                + " worstMs=%.1f worstChunk=%d,%d worstDim=%s worstFluidTicked=%d worstFluidSkipped=%d"
                + " worstShapeUpdates=%d paused=%b",
            t.chunks(), t.nested(), t.nanos() / 1e6,
            t.work().fluidTicked(), t.work().fluidSkipped(), t.work().shapeUpdates(),
            t.worstNanos() / 1e6, ChunkPos.getX(t.worstChunk()), ChunkPos.getZ(t.worstChunk()), t.worstDimension(),
            t.worstWork().fluidTicked(), t.worstWork().fluidSkipped(), t.worstWork().shapeUpdates(), paused);
    }
}

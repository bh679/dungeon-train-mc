package games.brennan.dungeontrain.ship.sable;

import games.brennan.dungeontrain.DungeonTrain;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.world.level.ChunkPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which of one dimension's Sable region files ({@code sublevels/r.X.Z.slvlr}, 32x32 chunks each) may hold
 * anything, so that a chunk load in a region with no trains never touches the disk.
 *
 * <h2>Why</h2>
 * <p>Sable looks for held sub-levels on <b>every</b> chunk load, and opens (creating it if missing) the
 * region's file to do so. Most of those files are empty, and every save closes the empty ones again. So
 * on a slow disk a player froze for 1.0 to 2.8 s when a new region came into view, or in the ticks after
 * an autosave, when the reopen waited for the same file's background close (player logs of 16 to 30 Dec
 * 2026: 12 stalls, 10 of them the wait).</p>
 *
 * <h2>The rule</h2>
 * <p>A region is left out only when its file was seen to be empty: missing or no longer than Sable's
 * header when the world loaded, or empty when a save pruned it. Opening a region's file for any reason
 * puts the region back in, so data can never be written behind the index's back. When in doubt (the
 * listing failed, or Sable is not the one DT knows, {@link SableRegionShape}) every region may hold data and
 * Sable behaves as it ships.</p>
 *
 * <p>Used on the thread that uses Sable's own file cache, like that cache. Off with
 * {@code -Ddungeontrain.sable.skipEmptyRegions=false}.</p>
 */
public final class SableRegionIndex {

    private static final Logger LOGGER = LoggerFactory.getLogger("DungeonTrain/SableSave");

    public static final String ENABLED_PROPERTY = "dungeontrain.sable.skipEmptyRegions";

    /** Dev builds only: opening a storage file sleeps this long first, to stand in for a slow disk. */
    public static final String DEV_DELAY_PROPERTY = "dungeontrain.debug.sableOpenDelayMs";

    /** Sable's header; everything a storage file holds comes after it. */
    static final long HEADER_BYTES = 4096;

    private static final Pattern REGION_FILE = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.slvlr");

    private static final boolean ENABLED = !"false".equalsIgnoreCase(System.getProperty(ENABLED_PROPERTY));

    private static final AtomicLong SKIPPED = new AtomicLong();
    private static final AtomicLong LOOKUPS = new AtomicLong();
    private static final AtomicLong LOOKUP_NANOS = new AtomicLong();
    private static final AtomicLong LOOKUP_MAX_NANOS = new AtomicLong();

    /** Regions whose file may hold data; null when that is not known. */
    private final LongSet mayHoldData;

    private SableRegionIndex(LongSet mayHoldData) {
        this.mayHoldData = mayHoldData;
    }

    /** The index for a world's {@code sublevels} folder, read from disk once. */
    public static SableRegionIndex open(Path folder) {
        return open(folder, ENABLED && SableRegionShape.ok());
    }

    static SableRegionIndex open(Path folder, boolean enabled) {
        if (!enabled) return new SableRegionIndex(null);
        LongSet found = new LongOpenHashSet();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "*.slvlr")) {
            for (Path file : files) {
                Matcher name = REGION_FILE.matcher(file.getFileName().toString());
                // Files.size, not the listing's own size: Windows may list a stale one after a crash.
                if (!name.matches() || Files.size(file) <= HEADER_BYTES) continue;
                found.add(ChunkPos.asLong(Integer.parseInt(name.group(1)), Integer.parseInt(name.group(2))));
            }
        } catch (NoSuchFileException e) {
            // Either no folder, so no files, or a file went away mid-listing: only the first is certain.
            if (Files.exists(folder)) return unknown(folder, e);
        } catch (IOException | RuntimeException e) { // DirectoryIteratorException is a RuntimeException
            return unknown(folder, e);
        }
        return new SableRegionIndex(found);
    }

    private static SableRegionIndex unknown(Path folder, Exception e) {
        LOGGER.warn("[DT-SableSave] could not list {}; every chunk load opens its train file", folder.getFileName(), e);
        return new SableRegionIndex(null);
    }

    /** False only when the region certainly has nothing saved. */
    public boolean mayHoldData(int regionX, int regionZ) {
        return mayHoldData == null || mayHoldData.contains(ChunkPos.asLong(regionX, regionZ));
    }

    /** The region's file is open, so it may be written to from here on. */
    public void onOpened(int regionX, int regionZ) {
        if (mayHoldData != null) mayHoldData.add(ChunkPos.asLong(regionX, regionZ));
    }

    /** The region's file was seen to be empty. {@code regionKey} is {@code ChunkPos.asLong(regionX, regionZ)}. */
    public void onEmpty(long regionKey) {
        if (mayHoldData != null) mayHoldData.remove(regionKey);
    }

    // ---- counters for the [DT-SableSave] line ----

    public static void recordSkipped() {
        SKIPPED.incrementAndGet();
    }

    /** A chunk load that did go to Sable's file cache, and maybe the disk. */
    public static void recordLookup(long nanos) {
        LOOKUPS.incrementAndGet();
        LOOKUP_NANOS.addAndGet(nanos);
        LOOKUP_MAX_NANOS.accumulateAndGet(nanos, Math::max);
    }

    /** What chunk loads cost since the last call, in every dimension; starts the count again. */
    public static String takeSummary() {
        return "chunk loads since the last save: " + SKIPPED.getAndSet(0) + " needed no train file, "
            + LOOKUPS.getAndSet(0) + " looked in one, " + LOOKUP_NANOS.getAndSet(0) / 1_000_000L
            + " ms, longest " + LOOKUP_MAX_NANOS.getAndSet(0) / 1_000_000L + " ms";
    }

    /** The dev builds' pretend slow disk; nothing in a release. */
    public static void devOpenDelay() {
        if (!DungeonTrain.isDevBuild()) return;
        long ms = Long.getLong(DEV_DELAY_PROPERTY, 0L);
        if (ms <= 0) return;
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

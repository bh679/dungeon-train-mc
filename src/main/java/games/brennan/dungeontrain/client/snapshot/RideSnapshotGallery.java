package games.brennan.dungeontrain.client.snapshot;

import com.mojang.logging.LogUtils;
import net.minecraft.Util;
import org.slf4j.Logger;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Store of the run's ride photos. Photos start in memory (a live texture); when the game has
 * headroom and a menu is open the director drains them to disk via {@link #flushSomeToDisk}
 * (the PNG is written off the client thread; {@link #completeWrites()} then releases the texture),
 * freeing VRAM/RAM mid-run. Two caps,
 * decided by {@link SnapshotRetention}, bound the store: at most {@code maxInMemory} unflushed
 * photos in memory (oldest dropped if no offload window is available — the old fixed-ring
 * behaviour) and at most {@code maxOnDisk} retained in total (oldest discarded, deleting its
 * file). The gallery is cleared on world leave by {@link RideSnapshotDirector}, so each run's
 * death screen only ever shows that run's photos.
 *
 * <p>While the death screen draws (between {@link #freeze()} and {@link #clear()}) the store is
 * frozen: no flush, eviction or release runs, so a texture being blitted can't be pulled out from
 * under the painter.</p>
 *
 * <p>All access is on the client main thread; the {@code synchronized} guards are belt-and-braces
 * against an unexpected caller (the director's pending-flag setters can fire on the network thread).</p>
 */
public final class RideSnapshotGallery {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Deque<RideSnapshot> SHOTS = new ArrayDeque<>();
    private static volatile boolean frozen;
    /** Save folder of the run the photos belong to, or null when it can't be reopened after a crash (a server). */
    private static String levelId;

    private RideSnapshotGallery() {}

    /** Append a freshly-captured (in-memory) photo and enforce both retention caps. */
    public static synchronized void add(RideSnapshot shot, int maxInMemory, int maxOnDisk) {
        SHOTS.addLast(shot);
        enforceCaps(maxInMemory, maxOnDisk);
    }

    /**
     * Put photos carried from before a nap ahead of this run's own, oldest first. Caps are applied on
     * the next {@link #add}, which drops the oldest (carried) ones first. Returns whether the caller
     * may delete the copies they came from: the run's photo list, which a crash would need, names them.
     */
    public static synchronized boolean addCarried(List<RideSnapshot> carried) {
        for (int i = carried.size() - 1; i >= 0; i--) SHOTS.addFirst(carried.get(i));
        return levelId == null || RideSnapshotDisk.writeIndexNow(indexJson());
    }

    /** The run photos are taken for from now on: its save folder, or null to keep no list of them. */
    public static synchronized void beginRun(String runLevelId) {
        levelId = runLevelId;
    }

    /** Save the list of photos on disk, so they can be found again if the game crashes. */
    private static void saveIndex() {
        if (levelId != null) RideSnapshotDisk.writeIndexAsync(indexJson(), Util.ioPool());
    }

    private static String indexJson() {
        List<NapRideIndex.Entry> entries = new ArrayList<>();
        for (RideSnapshot s : SHOTS) {
            if (s.isFlushed()) entries.add(NapRideIndex.Entry.of(s.diskPath().getFileName().toString(), s));
        }
        return NapRideIndex.toJson(levelId, entries);
    }

    /**
     * Start offloading up to {@code budget} in-memory photos to disk, in {@link OffloadOrder} (oldest
     * first, a photo whose write failed yields, and one that failed too often is left in memory). The PNG encode and
     * file write run on {@link Util#ioPool()}; {@link #completeWrites()} releases each texture once its
     * file has landed. Writes still running count against the budget, so with a budget of 1 only one
     * write (and one pixel copy) is ever in flight. No-op while frozen (death screen open). Returns how
     * many writes were started.
     */
    public static synchronized int flushSomeToDisk(int budget) {
        if (frozen || budget <= 0) return 0;
        int room = budget;
        for (RideSnapshot s : SHOTS) if (s.isWriting()) room--;
        List<RideSnapshot> shots = new ArrayList<>(SHOTS);
        boolean[] candidate = new boolean[shots.size()];
        int[] failures = new int[shots.size()];
        for (int i = 0; i < shots.size(); i++) {
            candidate[i] = shots.get(i).isInMemoryUnflushed();
            failures[i] = shots.get(i).writeFailures();
        }
        int started = 0;
        while (started < room) {
            int next = OffloadOrder.pick(candidate, failures, OffloadOrder.MAX_FAILURES);
            if (next < 0) break;
            candidate[next] = false; // one attempt per photo per call, started or not
            if (shots.get(next).startFlush(Util.ioPool())) started++;
        }
        return started;
    }

    /**
     * Collect finished background writes: each photo whose file landed points at it and releases its
     * texture; a failed one stays in memory for a later window. The director calls it in the same
     * menu-open window that starts writes. No-op while frozen, so no texture the death screen is
     * drawing is released under it.
     */
    public static synchronized void completeWrites() {
        if (frozen) return;
        int done = 0;
        for (RideSnapshot s : SHOTS) if (s.completeFlush()) done++;
        if (done > 0) {
            saveIndex();
            LOGGER.debug("[DungeonTrain] Offloaded {} ride snapshot(s) to disk (gallery={})", done, SHOTS.size());
        }
    }

    public static synchronized List<RideSnapshot> all() {
        return new ArrayList<>(SHOTS);
    }

    public static synchronized boolean isEmpty() {
        return SHOTS.isEmpty();
    }

    public static synchronized int size() {
        return SHOTS.size();
    }

    /** Freeze the store while the death screen draws — blocks flush / eviction / release. */
    public static synchronized void freeze() {
        frozen = true;
    }

    /** Lift the freeze (death screen dismissed without a world leave). */
    public static synchronized void unfreeze() {
        frozen = false;
    }

    public static synchronized boolean isFrozen() {
        return frozen;
    }

    /** Release every live texture, empty the store, and delete the run's disk files (run end / world leave). */
    public static synchronized void clear() {
        int n = SHOTS.size();
        releaseKeepingFiles();
        RideSnapshotDisk.deleteRunDir();
        if (n > 0) LOGGER.debug("[DungeonTrain] Ride gallery cleared ({} shots released)", n);
    }

    /** {@link #clear()} without deleting the files: the game is crashing, and the run may be reopened. */
    public static synchronized void releaseKeepingFiles() {
        for (RideSnapshot s : SHOTS) s.releaseTexture();
        SHOTS.clear();
        frozen = false;
        levelId = null;
    }

    /**
     * Apply the {@link SnapshotRetention} decision, fully discarding the chosen (oldest) photos. A photo
     * whose background write has already landed is collected first, so it counts (and is kept) as on
     * disk rather than being dropped as an in-memory photo with its file deleted. Collecting releases
     * that photo's texture, which is safe here: {@code add} runs from a capture, never under a screen
     * that draws photos, and nothing is collected while frozen.
     */
    private static void enforceCaps(int maxInMemory, int maxOnDisk) {
        int n = SHOTS.size();
        if (n == 0) return;
        boolean changed = false;
        if (!frozen) for (RideSnapshot s : SHOTS) changed |= s.completeFlush();
        boolean[] onDisk = new boolean[n];
        int i = 0;
        for (RideSnapshot s : SHOTS) onDisk[i++] = s.isFlushed();

        int[] remove = SnapshotRetention.toRemove(onDisk, maxInMemory, maxOnDisk);
        if (remove.length == 0) {
            if (changed) saveIndex();
            return;
        }

        Set<Integer> drop = new HashSet<>();
        for (int idx : remove) drop.add(idx);

        List<RideSnapshot> kept = new ArrayList<>(n - remove.length);
        i = 0;
        for (RideSnapshot s : SHOTS) {
            if (drop.contains(i)) s.discard();
            else kept.add(s);
            i++;
        }
        SHOTS.clear();
        SHOTS.addAll(kept);
        saveIndex();
    }
}

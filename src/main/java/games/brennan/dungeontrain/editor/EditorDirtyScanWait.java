package games.brennan.dungeontrain.editor;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * The bookkeeping of one deferred dirty scan: who is waiting for it, which chunks were asked for,
 * and how long it has waited. No Minecraft types, so the rules are unit-tested on their own;
 * {@link EditorDirtyScanQueue} does the loading and the replying.
 */
final class EditorDirtyScanWait {

    /**
     * Ticks without one more chunk arriving before scanning anyway. Progress, not elapsed time, and
     * short: a plot chunk that left range moments ago can be whole in memory and still read as
     * absent to {@code getChunkNow} for as long as nobody asks for it, which is how half the plots
     * sit for some seconds after a category is stamped. Waiting longer changes nothing for those,
     * and the scan's own read brings them back without touching the disk.
     */
    static final int NO_PROGRESS_TICKS = 20;

    /** Ticks to wait in all, however the loading is going, so the save-check screen always gets an answer. */
    static final int MAX_TICKS = 600;

    /** What a tick of waiting decided. */
    enum Step {
        /** Chunks still loading. */
        WAIT,
        /** Every chunk is in: scan now, nothing will block. */
        SCAN,
        /** Gave up waiting: scan now anyway, so the answer is still exact. */
        SCAN_TIMED_OUT
    }

    private final Set<UUID> waiters = new LinkedHashSet<>();
    private final Set<Long> ticketed = new LinkedHashSet<>();
    private int waitedTicks;
    private int stalledTicks;
    private int fewestMissing = Integer.MAX_VALUE;

    /** True while a scan is pending; a new request joins it instead of starting another. */
    boolean isWaiting() {
        return !waiters.isEmpty();
    }

    /** Add a player to the pending scan. Asking twice is one reply. */
    void join(UUID player) {
        waiters.add(player);
    }

    /**
     * Note that {@code missing} are wanted and answer the ones not asked for yet — the only ones the
     * caller has to place a ticket for.
     */
    Set<Long> ticket(Set<Long> missing) {
        Set<Long> fresh = new LinkedHashSet<>();
        for (Long chunk : missing) {
            if (ticketed.add(chunk)) fresh.add(chunk);
        }
        return fresh;
    }

    /** One server tick has passed; {@code missing} is how many wanted chunks are still not in. */
    Step tick(int missing) {
        if (missing <= 0) return Step.SCAN;
        waitedTicks++;
        if (missing < fewestMissing) {
            fewestMissing = missing;
            stalledTicks = 0;
        } else {
            stalledTicks++;
        }
        return stalledTicks >= NO_PROGRESS_TICKS || waitedTicks >= MAX_TICKS ? Step.SCAN_TIMED_OUT : Step.WAIT;
    }

    int waitedTicks() {
        return waitedTicks;
    }

    Set<UUID> waiters() {
        return Set.copyOf(waiters);
    }

    Set<Long> ticketed() {
        return Set.copyOf(ticketed);
    }

    /** Back to idle, ready for the next request. */
    void reset() {
        waiters.clear();
        ticketed.clear();
        waitedTicks = 0;
        stalledTicks = 0;
        fewestMissing = Integer.MAX_VALUE;
    }
}

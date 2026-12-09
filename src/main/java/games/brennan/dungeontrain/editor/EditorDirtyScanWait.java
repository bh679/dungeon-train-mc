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
     * Ticks to wait for the chunks before scanning anyway. Five seconds: longer than any stall the
     * blocking scan was reported for, short enough that the save-check screen never looks stuck.
     */
    static final int TIMEOUT_TICKS = 100;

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

    /** One server tick has passed; {@code allLoaded} says whether every wanted chunk is in. */
    Step tick(boolean allLoaded) {
        if (allLoaded) return Step.SCAN;
        return ++waitedTicks >= TIMEOUT_TICKS ? Step.SCAN_TIMED_OUT : Step.WAIT;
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
    }
}

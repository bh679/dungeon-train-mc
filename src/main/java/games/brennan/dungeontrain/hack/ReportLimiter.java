package games.brennan.dungeontrain.hack;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * How many hack reports the server takes: a few per player per minute and per hour, and a cap across all
 * players per minute. A report past either is dropped before anything is built, saved, sent or logged, so a
 * flood from one client costs the server almost nothing. Sliding windows; pure apart from the clock passed in.
 * Synchronized: reports arrive on the server thread, tests call it directly.
 */
public final class ReportLimiter {

    static final long MINUTE_MS = 60_000L;
    static final long HOUR_MS = 60L * MINUTE_MS;

    private final int perPlayerMinute;
    private final int perPlayerHour;
    private final int globalMinute;
    private final Map<UUID, Deque<Long>> byPlayer = new HashMap<>();
    private final Deque<Long> global = new ArrayDeque<>();

    public ReportLimiter(int perPlayerMinute, int perPlayerHour, int globalMinute) {
        this.perPlayerMinute = perPlayerMinute;
        this.perPlayerHour = perPlayerHour;
        this.globalMinute = globalMinute;
    }

    /** True (and counted) when {@code player} may report at {@code nowMs}; false when over a limit. */
    public synchronized boolean tryAcquire(UUID player, long nowMs) {
        if (player == null) return false;
        prune(global, nowMs - MINUTE_MS);
        if (global.size() >= globalMinute) return false;
        Deque<Long> times = byPlayer.computeIfAbsent(player, u -> new ArrayDeque<>());
        prune(times, nowMs - HOUR_MS);
        if (times.size() >= perPlayerHour || countSince(times, nowMs - MINUTE_MS) >= perPlayerMinute) {
            return false;
        }
        times.addLast(nowMs);
        global.addLast(nowMs);
        dropIdle(nowMs);
        return true;
    }

    /** Players tracked (tests: the map does not grow without limit). */
    synchronized int trackedPlayers() {
        return byPlayer.size();
    }

    private void dropIdle(long nowMs) {
        Iterator<Deque<Long>> it = byPlayer.values().iterator();
        while (it.hasNext()) {
            Deque<Long> d = it.next();
            prune(d, nowMs - HOUR_MS);
            if (d.isEmpty()) it.remove();
        }
    }

    private static void prune(Deque<Long> times, long cutoff) {
        while (!times.isEmpty() && times.peekFirst() <= cutoff) times.removeFirst();
    }

    private static int countSince(Deque<Long> times, long cutoff) {
        int n = 0;
        Iterator<Long> it = times.descendingIterator();
        while (it.hasNext() && it.next() > cutoff) n++;
        return n;
    }
}

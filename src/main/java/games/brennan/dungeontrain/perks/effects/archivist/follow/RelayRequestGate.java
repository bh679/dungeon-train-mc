package games.brennan.dungeontrain.perks.effects.archivist.follow;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Per-player limit on relay calls: at most one in flight, and at least {@code gapMs} between the starts
 * of two. A call that is turned away is simply not made; the caller shows what it already holds.
 * Thread-safe: callbacks release from the HTTP pool's threads.
 */
final class RelayRequestGate {

    private final long gapMs;
    private final LongSupplier clock;
    private final Map<UUID, Long> lastStart = new ConcurrentHashMap<>();
    private final Set<UUID> inFlight = ConcurrentHashMap.newKeySet();

    RelayRequestGate(long gapMs, LongSupplier clock) {
        this.gapMs = gapMs;
        this.clock = clock;
    }

    /** True, and the slot taken, when {@code player} may start a call now; pair with {@link #release}. */
    synchronized boolean tryStart(UUID player) {
        long now = clock.getAsLong();
        Long last = lastStart.get(player);
        if (last != null && now - last < gapMs && now >= last) return false;
        if (!inFlight.add(player)) return false;
        lastStart.put(player, now);
        return true;
    }

    /** The call {@code player} started has answered (or failed). */
    void release(UUID player) {
        inFlight.remove(player);
    }

    boolean busy(UUID player) {
        return inFlight.contains(player);
    }

    void forget(UUID player) {
        lastStart.remove(player);
        inFlight.remove(player);
    }

    void clear() {
        lastStart.clear();
        inFlight.clear();
    }
}

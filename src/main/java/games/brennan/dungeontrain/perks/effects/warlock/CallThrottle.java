package games.brennan.dungeontrain.perks.effects.warlock;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * How often Teleport Player's call may reach a player: a caller sends one request per
 * {@link #CALLER_GAP_TICKS}, and a player is sent one request per {@link #TARGET_GAP_TICKS} whoever
 * calls. Times are game ticks; a time from another clock (ahead of now) counts as run out.
 * Server thread only.
 */
final class CallThrottle {

    static final long CALLER_GAP_TICKS = 5 * 20;
    static final long TARGET_GAP_TICKS = 10 * 20;

    private final Map<UUID, Long> lastByCaller = new HashMap<>();
    private final Map<UUID, Long> lastToTarget = new HashMap<>();

    /** Ticks before {@code caller} may send {@code target} a request; 0 when it may now. */
    long waitTicks(UUID caller, UUID target, long now) {
        return Math.max(left(lastByCaller.get(caller), CALLER_GAP_TICKS, now),
            left(lastToTarget.get(target), TARGET_GAP_TICKS, now));
    }

    /** {@code caller} sent {@code target} a request at {@code now}. */
    void sent(UUID caller, UUID target, long now) {
        lastByCaller.put(caller, now);
        lastToTarget.put(target, now);
        lastByCaller.values().removeIf(t -> left(t, CALLER_GAP_TICKS, now) == 0);
        lastToTarget.values().removeIf(t -> left(t, TARGET_GAP_TICKS, now) == 0);
    }

    void forget(UUID player) {
        lastByCaller.remove(player);
        lastToTarget.remove(player);
    }

    void clear() {
        lastByCaller.clear();
        lastToTarget.clear();
    }

    int size() {
        return lastByCaller.size() + lastToTarget.size();
    }

    private static long left(Long at, long gap, long now) {
        if (at == null || at > now) return 0;
        return Math.max(0, at + gap - now);
    }
}

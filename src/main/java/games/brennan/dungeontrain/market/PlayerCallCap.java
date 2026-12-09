package games.brennan.dungeontrain.market;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * How many relay calls each player has out at once. A call past the cap is not made: it answers at once
 * with {@code refused}, so one player can't fill a queue every other player's trades share. Thread-safe.
 */
final class PlayerCallCap {

    private final int max;
    private final Map<UUID, Integer> out = new ConcurrentHashMap<>();

    PlayerCallCap(int max) {
        this.max = max;
    }

    /** Runs {@code call} unless {@code player} already has {@code max} calls out; counts it until it completes. */
    <T> CompletableFuture<T> run(UUID player, Supplier<CompletableFuture<T>> call, Supplier<T> refused) {
        if (out.merge(player, 1, Integer::sum) > max) {
            release(player);
            return CompletableFuture.completedFuture(refused.get());
        }
        CompletableFuture<T> f;
        try {
            f = call.get();
        } catch (RuntimeException e) {
            release(player);
            throw e;
        }
        return f.whenComplete((r, err) -> release(player));
    }

    /** Calls {@code player} has out now. */
    int outstanding(UUID player) {
        return out.getOrDefault(player, 0);
    }

    /** One call answered; the entry goes when none are left (atomic per key). */
    private void release(UUID player) {
        out.computeIfPresent(player, (k, n) -> n <= 1 ? null : n - 1);
    }
}

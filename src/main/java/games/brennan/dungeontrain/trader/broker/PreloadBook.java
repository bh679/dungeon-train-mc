package games.brennan.dungeontrain.trader.broker;

import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Bookkeeping for {@link BrokerPreload}: which (trader, player) pairs have their trades read, which are
 * being read, and when each was read. Times are server ticks. Pure and server-thread only, for tests.
 *
 * @param <T> what a read holds
 */
final class PreloadBook<T> {

    /** A pair read this recently is not read again. */
    static final long FRESH_TICKS = 20L * 120;
    /** A read older than this is not handed to a window (the window reads for itself). */
    static final long USABLE_TICKS = 20L * 600;

    record Key(UUID trader, UUID player) {}

    private record Entry<T>(T value, long readAt) {}

    private final Map<Key, Entry<T>> entries = new HashMap<>();
    private final Set<Key> inFlight = new HashSet<>();

    /** Whether the pair should be read now: nothing fresh held for it, and no read already out. */
    boolean due(Key key, long now) {
        if (inFlight.contains(key)) return false;
        Entry<T> e = entries.get(key);
        return e == null || now - e.readAt >= FRESH_TICKS;
    }

    void begin(Key key) {
        inFlight.add(key);
    }

    /**
     * A read came back. Kept only while its pair is still wanted: a trader gone or a player logged out
     * meanwhile drops it. {@code value} null (the read failed) keeps nothing, and the pair may read again.
     */
    void finish(Key key, @Nullable T value, long now) {
        if (!inFlight.remove(key) || value == null) return;
        entries.put(key, new Entry<>(value, now));
    }

    /** A window closing leaves what it last read, so opening it again shows that at once. */
    void put(Key key, T value, long now) {
        entries.put(key, new Entry<>(value, now));
    }

    /** The pair's read for a window opening now, removed; null when there is none usable. */
    @Nullable
    T take(Key key, long now) {
        Entry<T> e = entries.remove(key);
        return e == null || now - e.readAt > USABLE_TICKS ? null : e.value;
    }

    void forgetTrader(UUID trader) {
        entries.keySet().removeIf(k -> k.trader.equals(trader));
        inFlight.removeIf(k -> k.trader.equals(trader));
    }

    void forgetPlayer(UUID player) {
        entries.keySet().removeIf(k -> k.player.equals(player));
        inFlight.removeIf(k -> k.player.equals(player));
    }

    void clear() {
        entries.clear();
        inFlight.clear();
    }

    int size() {
        return entries.size();
    }
}

package games.brennan.dungeontrain.market;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * How often one player's trader windows may open a market visit. Opening a visit is a relay mutation,
 * and a window opens on every right click, so without this a player clicking a trader over and over
 * would queue one call per click. Inside the gap the window still opens and reads; the visit opens on
 * a later read. Time is the server tick. Thread-safe.
 */
public final class VisitOpenGate {

    /** Ticks between two visit opens for the same player (3 s). */
    public static final int GAP_TICKS = 60;

    private static final Map<UUID, Long> LAST = new ConcurrentHashMap<>();

    private VisitOpenGate() {}

    /** Takes a visit open for {@code player} at {@code now} if the gap has passed; false means not now. */
    public static boolean tryOpen(UUID player, long now) {
        boolean[] ok = {false};
        LAST.compute(player, (k, last) -> {
            if (last != null && now - last < GAP_TICKS && now >= last) return last;
            ok[0] = true;
            return now;
        });
        return ok[0];
    }

    static void forget(UUID player) {
        LAST.remove(player);
    }

    static void clear() {
        LAST.clear();
    }
}

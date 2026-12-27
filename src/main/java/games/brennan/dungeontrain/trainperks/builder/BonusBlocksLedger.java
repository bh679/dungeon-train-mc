package games.brennan.dungeontrain.trainperks.builder;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Who has a share waiting in which carriage's Bonus Blocks chest, this session only. A share counts
 * as had for the life when the chest is first touched, not when it is set down: a carriage rebuilt
 * before anyone reached it (the train after a relog, say) loses its chest, and puts out another.
 *
 * @param <C> the carriage; compared by {@code equals}, so a rebuilt one is a new carriage here
 */
final class BonusBlocksLedger<C> {

    private static final class Entry {
        final Set<UUID> waiting = new HashSet<>();
        boolean touched;
    }

    private final Map<C, Entry> entries = new HashMap<>();

    /** {@code player}'s share went into {@code carriage}'s chest. */
    void put(C carriage, UUID player) {
        entries.computeIfAbsent(carriage, c -> new Entry()).waiting.add(player);
    }

    /** Whether {@code player}'s share is in the chest and not yet counted. */
    boolean isWaiting(C carriage, UUID player) {
        Entry e = entries.get(carriage);
        return e != null && e.waiting.contains(player);
    }

    /** The chest is no longer as it was left: every share in it now counts. */
    void touch(C carriage) {
        Entry e = entries.get(carriage);
        if (e != null) e.touched = true;
    }

    /** Whether {@code player}'s share here is now to be counted; true once, then it is no longer waiting. */
    boolean settle(C carriage, UUID player) {
        Entry e = entries.get(carriage);
        return e != null && e.touched && e.waiting.remove(player);
    }

    /** A new life: what waited for the last one is not this one's. */
    void forgetPlayer(UUID player) {
        for (Entry e : entries.values()) e.waiting.remove(player);
    }

    /** Drop every carriage that is gone. */
    void keepOnly(Predicate<C> live) {
        entries.keySet().removeIf(c -> !live.test(c));
    }

    void clear() {
        entries.clear();
    }
}

package games.brennan.dungeontrain.wind;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * Each player's last "out in the cold?" answer, so {@link EndFrostbite} doesn't re-scan the blocks around them on
 * every tick of an End band. An answer holds while the player stays in the same world block, for
 * {@value #RECHECK_TICKS} ticks at most: a wall can go up or come down beside someone standing still, and a player
 * walking against a moving train stays in one world block while the carriage slides past under them.
 *
 * <p>Server thread only.</p>
 */
final class ColdVerdicts {

    /** Ticks an answer may be reused: a quarter of a second, too short to notice at a doorway. */
    static final long RECHECK_TICKS = 5L;

    private record Verdict(long block, long tick, boolean cold) {

        /** A clock that ran backwards (it restarts across a rest) never keeps an old answer alive. */
        boolean holds(long atBlock, long now) {
            return block == atBlock && now >= tick && now - tick < RECHECK_TICKS;
        }
    }

    private final Map<UUID, Verdict> byPlayer = new HashMap<>();

    /** The answer for {@code player} in {@code block} (a packed block position) at tick {@code now}, asking {@code scan} only when needed. */
    boolean get(UUID player, long block, long now, BooleanSupplier scan) {
        Verdict last = byPlayer.get(player);
        if (last != null && last.holds(block, now)) return last.cold();
        boolean cold = scan.getAsBoolean();
        byPlayer.put(player, new Verdict(block, now, cold));
        return cold;
    }

    void forget(UUID player) {
        byPlayer.remove(player);
    }

    void clear() {
        byPlayer.clear();
    }
}

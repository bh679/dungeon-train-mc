package games.brennan.dungeontrain.perks.effects.builder;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Keeps a Bonus Blocks chest out of the shared carriage it sits in: the chest is put down for the
 * players on this train, never part of the other player's build, so {@code SableBlockChangeGuardMixin}
 * must not queue its cell for the relay. Placing it runs inside {@link #run}; a player breaking it is
 * announced first ({@link #expectBreak}) and the guard consumes that one change; an announcement
 * whose break was cancelled lapses after a second.
 *
 * <p>Server thread only, like {@code GrowthContext}.</p>
 */
public final class BonusBlocksContext {

    private static final ThreadLocal<Boolean> ACTIVE = ThreadLocal.withInitial(() -> Boolean.FALSE);
    /** Announced breaks and when they were announced (ms); one not used within {@link #BREAK_TTL_MS} lapses. */
    private static final Map<String, Long> EXPECTED_BREAKS = new ConcurrentHashMap<>();
    private static final long BREAK_TTL_MS = 1000;

    private BonusBlocksContext() {}

    /** Whether the block change being handled right now is a Bonus Blocks chest going down. */
    public static boolean isActive() {
        return ACTIVE.get();
    }

    /** Run {@code action} as Bonus Blocks placement. */
    public static void run(Runnable action) {
        Boolean previous = ACTIVE.get();
        ACTIVE.set(Boolean.TRUE);
        try {
            action.run();
        } finally {
            ACTIVE.set(previous);
        }
    }

    /** A player is about to break the Bonus Blocks chest at {@code x, y, z} in {@code subLevelId}. */
    public static void expectBreak(UUID subLevelId, int x, int y, int z) {
        long now = System.currentTimeMillis();
        EXPECTED_BREAKS.values().removeIf(at -> now - at > BREAK_TTL_MS);
        EXPECTED_BREAKS.put(key(subLevelId, x, y, z), now);
    }

    /**
     * Whether the change at {@code x, y, z} in {@code subLevelId} is Bonus Blocks' own and must not be
     * uploaded. An announced break is used up by the one change it announced.
     */
    public static boolean skipsUpload(UUID subLevelId, int x, int y, int z) {
        if (isActive()) return true;
        if (EXPECTED_BREAKS.isEmpty()) return false;
        Long at = EXPECTED_BREAKS.remove(key(subLevelId, x, y, z));
        return at != null && System.currentTimeMillis() - at <= BREAK_TTL_MS;
    }

    private static String key(UUID subLevelId, int x, int y, int z) {
        return subLevelId + ":" + x + "," + y + "," + z;
    }
}

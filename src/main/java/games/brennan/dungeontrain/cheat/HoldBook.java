package games.brennan.dungeontrain.cheat;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The pure bookkeeping behind {@link ProtectionHolds}: who is held, for which reasons, until which
 * server tick. No Minecraft types, so the rules (caps, expiry, per-reason release) are unit-tested
 * directly.
 *
 * <p>Server thread only, like every caller of {@link ProtectionHolds}.</p>
 */
final class HoldBook {

    /** Why a player is being kept from harm, and the longest that reason may ever last. */
    enum Reason {
        /**
         * The intro cinematic, including its chunk preload and the story hold after it. The real
         * window is the configured duration plus about 2,240 ticks of waits; the cap leaves room for
         * a longer configured cinematic without ever reaching "the rest of the life".
         */
        INTRO(6000),
        /** {@code /dtp}, {@code /dungeontrain spawn}, relocation and waking a held train on respawn. */
        PLACEMENT(1200),
        /** Portal-room rescue, void-totem landing, frame returns: the client's deck hold. */
        RESCUE(200);

        final int maxTicks;

        Reason(int maxTicks) {
            this.maxTicks = maxTicks;
        }
    }

    private final Map<UUID, EnumMap<Reason, Long>> holds = new HashMap<>();

    /** Hold {@code id} for {@code reason} until {@code now + ticks}, never past the reason's cap. */
    void hold(UUID id, Reason reason, int ticks, long now) {
        int clamped = Math.max(1, Math.min(ticks, reason.maxTicks));
        holds.computeIfAbsent(id, k -> new EnumMap<>(Reason.class)).put(reason, now + clamped);
    }

    /** End one reason's hold; any other reason holding the same player stays. */
    void release(UUID id, Reason reason) {
        EnumMap<Reason, Long> mine = holds.get(id);
        if (mine == null) return;
        mine.remove(reason);
        if (mine.isEmpty()) holds.remove(id);
    }

    /** Drop every hold on {@code id} (logout, death). */
    void forget(UUID id) {
        holds.remove(id);
    }

    void clear() {
        holds.clear();
    }

    /** Is {@code id} held by any reason that has not yet run out at {@code now}? */
    boolean isHeld(UUID id, long now) {
        EnumMap<Reason, Long> mine = holds.get(id);
        if (mine == null) return false;
        for (long until : mine.values()) {
            if (now < until) return true;
        }
        return false;
    }

    /** Drop every hold that has run out at {@code now}. */
    void expire(long now) {
        holds.values().forEach(mine -> mine.values().removeIf(until -> now >= until));
        holds.values().removeIf(Map::isEmpty);
    }

    boolean isEmpty() {
        return holds.isEmpty();
    }
}

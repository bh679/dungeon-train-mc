package games.brennan.dungeontrain.event;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;

/**
 * Per-player roof-run streaks for {@link RoofRunEvents}, kept apart from the level scan so the rules
 * can be tested without a world.
 *
 * <h2>Distance, not anchors</h2>
 * Every reading carries {@code t}, the player's position along the train (blocks, in one coordinate
 * shared by every group of the train). A streak keeps the lowest and highest {@code t} the player was
 * on top at, and the roofs ({@link Reading#roofStartT}..{@link Reading#roofEndT}) they were actually
 * over. A roof counts as <em>crossed</em> once the streak has been on top both behind its back end and
 * past its front end: the whole roof lies strictly inside {@code (minT, maxT)}. Climbing onto a roof
 * end and stepping back down the same end crosses nothing, and pad decks alone never pay.
 *
 * <h2>Continuity</h2>
 * "Touched on the scan right before this one, in the same level, with the same group size". The level
 * is part of the test because game time is per world: a new world's clock starts again from low
 * numbers, so a streak left over from the previous world (same JVM, same player UUID, after Board anew)
 * could otherwise line up with it and pay out a run nobody made. Callers also {@link #clear} on death,
 * respawn, logout and dimension change, and {@link #clearAll} on server stop; the level key is the
 * second lock.
 *
 * <p>Server-thread only.</p>
 */
final class RoofRunStreaks {

    /** What one scan found the player doing, lowest priority first (see {@link RoofRunEvents}). */
    enum Kind { OFF, ON_TOP_OTHER, ON_ROOF, BELOW_ROOF }

    /**
     * One scan's reading. {@code t}, {@code groupSize} and the roof span are only read when the
     * player is on top ({@link Kind#ON_ROOF} or {@link Kind#ON_TOP_OTHER}); the roof span only for
     * {@link Kind#ON_ROOF}.
     *
     * @param anchor the anchor pIdx of the group whose roof this is
     */
    record Reading(Kind kind, double t, int groupSize, int anchor, double roofStartT, double roofEndT) {
        static final Reading OFF = new Reading(Kind.OFF, 0, 1, 0, 0, 0);
        static final Reading BELOW_ROOF = new Reading(Kind.BELOW_ROOF, 0, 1, 0, 0, 0);

        static Reading onRoof(double t, int groupSize, int anchor, double roofStartT, double roofEndT) {
            return new Reading(Kind.ON_ROOF, t, groupSize, anchor, roofStartT, roofEndT);
        }

        static Reading onTopOther(double t, int groupSize) {
            return new Reading(Kind.ON_TOP_OTHER, t, groupSize, 0, 0, 0);
        }

        boolean onTop() {
            return kind == Kind.ON_ROOF || kind == Kind.ON_TOP_OTHER;
        }
    }

    private final long scanPeriod;
    private final Map<UUID, Streak> streaks = new HashMap<>();

    RoofRunStreaks(long scanPeriod) {
        this.scanPeriod = scanPeriod;
    }

    /**
     * Record one scan for {@code player} and return the number of roofs crossed so far in the current
     * run, if at least one.
     *
     * @param level an identity for the level being scanned (its dimension key, with the server)
     */
    OptionalInt observe(UUID player, Object level, Reading reading, long now) {
        if (!reading.onTop()) {
            streaks.remove(player);
            return OptionalInt.empty();
        }
        Streak s = streaks.get(player);
        boolean continuous = s != null
            && s.lastScan == now - scanPeriod
            && Objects.equals(s.level, level)
            && s.groupSize == reading.groupSize();
        Streak base = continuous ? s : Streak.start(reading, level);
        Streak next = base.extend(reading, now);
        streaks.put(player, next);
        int crossed = next.roofsCrossed();
        return crossed > 0 ? OptionalInt.of(crossed) : OptionalInt.empty();
    }

    void clear(UUID player) {
        streaks.remove(player);
    }

    void clearAll() {
        streaks.clear();
    }

    /** Drop streaks of players no longer on the server. */
    void retainOnly(Set<UUID> online) {
        streaks.keySet().retainAll(online);
    }

    boolean has(UUID player) {
        return streaks.containsKey(player);
    }

    /** A roof the run has been over, by its span along the train. */
    private record Roof(double startT, double endT) {}

    private record Streak(double minT, double maxT, long lastScan, int groupSize, Object level,
                          Map<Integer, Roof> roofs) {

        static Streak start(Reading r, Object level) {
            return new Streak(r.t(), r.t(), Long.MIN_VALUE, r.groupSize(), level, Map.of());
        }

        Streak extend(Reading r, long now) {
            Map<Integer, Roof> nextRoofs = roofs;
            if (r.kind() == Kind.ON_ROOF && !roofs.containsKey(r.anchor())) {
                Map<Integer, Roof> copy = new HashMap<>(roofs);
                copy.put(r.anchor(), new Roof(r.roofStartT(), r.roofEndT()));
                nextRoofs = Map.copyOf(copy);
            }
            return new Streak(Math.min(minT, r.t()), Math.max(maxT, r.t()), now, groupSize, level,
                nextRoofs);
        }

        int roofsCrossed() {
            int n = 0;
            for (Roof roof : roofs.values()) {
                if (minT < roof.startT() && maxT > roof.endT()) n++;
            }
            return n;
        }
    }
}

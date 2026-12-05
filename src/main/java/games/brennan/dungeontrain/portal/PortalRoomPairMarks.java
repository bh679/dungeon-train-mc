package games.brennan.dungeontrain.portal;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * One player's per-pair marks for visit-ruled rooms in the world they are in ({@link PortalRoomVisits}).
 * Kept on the player ({@code ModDataAttachments#PORTAL_ROOM_PAIR_MARKS}) so a save and quit keeps them.
 * Pair keys only name places in their own world, so these never join the cross-world copy
 * ({@link GlobalRoomVisits}).
 *
 * <ul>
 *   <li>{@code reserved} — rooms stamped for this player and not yet walked into, as
 *       {@code "<pairKey>|<room>"}. They count as visited for the player's other rolls, so two
 *       dimensional carriages planned before the player reaches either are not both the lobby.</li>
 *   <li>{@code counted} — {@code "<pairKey>|<room>"} visits already counted, so walking back into
 *       the same pair is not a second visit.</li>
 * </ul>
 *
 * <p>Immutable; each list is capped at {@link #MAX_MARKS}, oldest out. No Minecraft types.</p>
 */
public record PortalRoomPairMarks(List<String> reserved, List<String> counted) {

    public static final int MAX_MARKS = 64;
    public static final PortalRoomPairMarks EMPTY = new PortalRoomPairMarks(List.of(), List.of());

    public static final Codec<PortalRoomPairMarks> CODEC = RecordCodecBuilder.create(in -> in.group(
        Codec.STRING.listOf().optionalFieldOf("reserved", List.of()).forGetter(PortalRoomPairMarks::reserved),
        Codec.STRING.listOf().optionalFieldOf("counted", List.of()).forGetter(PortalRoomPairMarks::counted)
    ).apply(in, PortalRoomPairMarks::new));

    public PortalRoomPairMarks {
        reserved = List.copyOf(reserved);
        counted = List.copyOf(counted);
    }

    public boolean isEmpty() {
        return reserved.isEmpty() && counted.isEmpty();
    }

    static String key(int pairKey, String room) {
        return pairKey + "|" + room;
    }

    private static String pairPrefix(int pairKey) {
        return pairKey + "|";
    }

    /** {@code room} reserved at {@code pairKey}, replacing whatever that pair held. */
    public PortalRoomPairMarks reserve(int pairKey, String room) {
        List<String> next = withoutPair(reserved, pairKey);
        next.add(key(pairKey, room));
        return new PortalRoomPairMarks(capped(next), counted);
    }

    /**
     * {@link #reserve} unless the player already walked into {@code room} at {@code pairKey}: a pair
     * re-stamped after a restart must not count the room a second time for the player's other rolls.
     */
    public PortalRoomPairMarks reserveUnlessCounted(int pairKey, String room) {
        return isCounted(pairKey, room) ? this : reserve(pairKey, room);
    }

    /** {@code pairKey}'s reservation dropped. */
    public PortalRoomPairMarks release(int pairKey) {
        List<String> next = withoutPair(reserved, pairKey);
        return next.size() == reserved.size() ? this : new PortalRoomPairMarks(next, counted);
    }

    /** Whether a visit to {@code room} at {@code pairKey} was already counted. */
    public boolean isCounted(int pairKey, String room) {
        return counted.contains(key(pairKey, room));
    }

    /** {@code room} at {@code pairKey} marked counted. */
    public PortalRoomPairMarks markCounted(int pairKey, String room) {
        if (isCounted(pairKey, room)) return this;
        List<String> next = new ArrayList<>(counted);
        next.add(key(pairKey, room));
        return new PortalRoomPairMarks(reserved, capped(next));
    }

    /** One per room reserved at a pair other than {@code exceptPair}. */
    public Map<String, Integer> reservedCountsExcept(int exceptPair) {
        Map<String, Integer> out = new HashMap<>();
        String skip = pairPrefix(exceptPair);
        for (String entry : reserved) {
            if (entry.startsWith(skip)) continue;
            int bar = entry.indexOf('|');
            if (bar < 0 || bar == entry.length() - 1) continue;
            out.merge(entry.substring(bar + 1), 1, Integer::sum);
        }
        return out;
    }

    private static List<String> withoutPair(List<String> entries, int pairKey) {
        String prefix = pairPrefix(pairKey);
        List<String> out = new ArrayList<>(entries.size() + 1);
        for (String entry : entries) {
            if (!entry.startsWith(prefix)) out.add(entry);
        }
        return out;
    }

    private static List<String> capped(List<String> entries) {
        int over = entries.size() - MAX_MARKS;
        return over > 0 ? entries.subList(over, entries.size()) : entries;
    }
}

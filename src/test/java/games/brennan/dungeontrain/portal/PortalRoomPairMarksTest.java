package games.brennan.dungeontrain.portal;

import com.mojang.serialization.JsonOps;
import games.brennan.dungeontrain.track.variant.OrderedGroupRoll;
import games.brennan.dungeontrain.track.variant.TrackVariantGroup;
import games.brennan.dungeontrain.track.variant.VisitRules;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link PortalRoomPairMarks} and the visit view {@link PortalRoomVisits#view} builds from it. */
class PortalRoomPairMarksTest {

    private static final List<TrackVariantGroup.Member> CMRA = List.of(
        new TrackVariantGroup.Member("cmra_lobby", 10).withVisits(
            VisitRules.NONE.withOrder(1).withAfterVisits(1).withLaterWeight(2)),
        new TrackVariantGroup.Member("cmra_hallway_basic", 50).withVisits(VisitRules.NONE.withOrder(2)));

    private static String only(ToIntFunction<String> view) {
        List<OrderedGroupRoll.Weighted> pool = OrderedGroupRoll.pool(0, CMRA, CMRA, view).members();
        assertEquals(1, pool.size());
        return pool.get(0).member().id();
    }

    @Test
    @DisplayName("a new world whose login merged in the lobby from the last run rolls the hallway step")
    void carriedVisitSkipsLobby() {
        Map<String, Integer> merged = GlobalRoomVisits.mergeCounts(Map.of(), Map.of("cmra_lobby", 1));
        assertEquals("cmra_hallway_basic", only(PortalRoomVisits.view(merged, PortalRoomPairMarks.EMPTY, 7)));
        assertEquals("cmra_lobby", only(PortalRoomVisits.view(Map.of(), PortalRoomPairMarks.EMPTY, 7)));
    }

    @Test
    @DisplayName("a reserved lobby at another pair counts as seen; at this pair it does not")
    void reservationCountsElsewhereOnly() {
        PortalRoomPairMarks marks = PortalRoomPairMarks.EMPTY.reserve(3, "cmra_lobby");
        assertEquals("cmra_hallway_basic", only(PortalRoomVisits.view(Map.of(), marks, 4)));
        assertEquals("cmra_lobby", only(PortalRoomVisits.view(Map.of(), marks, 3)));
        assertEquals("cmra_lobby", only(PortalRoomVisits.view(Map.of(), marks.release(3), 4)));
    }

    @Test
    @DisplayName("marks survive a save (codec round trip), so a restart keeps the reservation")
    void codecRoundTrip() {
        PortalRoomPairMarks marks = PortalRoomPairMarks.EMPTY.reserve(-12, "cmra_lobby").markCounted(5, "cmra_hallway_basic");
        var json = PortalRoomPairMarks.CODEC.encodeStart(JsonOps.INSTANCE, marks).getOrThrow();
        assertEquals(marks, PortalRoomPairMarks.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow());
    }

    @Test
    @DisplayName("pair keys do not match by prefix: pair 5 is not pair 15 or -5")
    void pairKeysExact() {
        PortalRoomPairMarks marks = PortalRoomPairMarks.EMPTY.reserve(15, "a").reserve(-5, "b").reserve(5, "c");
        assertEquals(Map.of("a", 1, "b", 1), marks.reservedCountsExcept(5));
        assertEquals(List.of("15|a", "-5|b"), marks.release(5).reserved());
    }

    @Test
    @DisplayName("counting is once per pair and room; re-reserving a pair replaces its room")
    void countedOnceAndReserveReplaces() {
        PortalRoomPairMarks marks = PortalRoomPairMarks.EMPTY.markCounted(1, "cmra_lobby");
        assertTrue(marks.isCounted(1, "cmra_lobby"));
        assertFalse(marks.isCounted(2, "cmra_lobby"));
        assertSame(marks, marks.markCounted(1, "cmra_lobby"));
        assertEquals(List.of("1|b"), PortalRoomPairMarks.EMPTY.reserve(1, "a").reserve(1, "b").reserved());
    }

    @Test
    @DisplayName("each list keeps only the newest marks")
    void capped() {
        PortalRoomPairMarks marks = PortalRoomPairMarks.EMPTY;
        for (int i = 0; i < PortalRoomPairMarks.MAX_MARKS + 10; i++) {
            marks = marks.reserve(i, "r").markCounted(i, "r");
        }
        assertEquals(PortalRoomPairMarks.MAX_MARKS, marks.reserved().size());
        assertEquals(PortalRoomPairMarks.MAX_MARKS, marks.counted().size());
        assertEquals("10|r", marks.reserved().get(0));
        assertFalse(marks.isCounted(0, "r"));
    }

    @Test
    @DisplayName("a pair re-stamped after a restart is not reserved again once its room was walked into")
    void restampAfterVisitNotReserved() {
        PortalRoomPairMarks entered = PortalRoomPairMarks.EMPTY.markCounted(9, "cmra_lobby");
        assertSame(entered, entered.reserveUnlessCounted(9, "cmra_lobby"));
        assertEquals(List.of("9|cmra_lobby"), PortalRoomPairMarks.EMPTY.reserveUnlessCounted(9, "cmra_lobby").reserved());
    }
}

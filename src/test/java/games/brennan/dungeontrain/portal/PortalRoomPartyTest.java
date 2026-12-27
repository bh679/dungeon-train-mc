package games.brennan.dungeontrain.portal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("A room is rolled for everyone with the train")
class PortalRoomPartyTest {

    private static ToIntFunction<String> counts(Map<String, Integer> counts) {
        return room -> counts.getOrDefault(room, 0);
    }

    @Test
    @DisplayName("one Kid mode rider among adults makes the room Kid safe")
    void anyKidIsKidSafe() {
        Set<String> kids = Set.of("friend");
        assertTrue(PortalRoomParty.any(List.of("nearest", "friend"), kids::contains));
        assertFalse(PortalRoomParty.any(List.of("nearest", "other"), kids::contains));
    }

    @Test
    @DisplayName("nobody about is not Kid safe, as a roll with no rider was before")
    void emptyIsNotKidSafe() {
        assertFalse(PortalRoomParty.any(List.<String>of(), rider -> true));
        assertFalse(PortalRoomParty.NONE.kidSafe());
        assertFalse(PortalRoomParty.NONE.ownShelfBoostPending());
        assertNull(PortalRoomParty.NONE.nearest());
        assertNull(PortalRoomParty.NONE.lead());
    }

    @Test
    @DisplayName("visit rules read each room's lowest count among the riders")
    void lowestVisitsPerRoom() {
        ToIntFunction<String> nearest = counts(Map.of("lobby", 2, "hall", 1));
        ToIntFunction<String> friend = counts(Map.of("hall", 3));
        ToIntFunction<String> view = PortalRoomParty.lowestVisits(List.of(nearest, friend));
        assertEquals(0, view.applyAsInt("lobby"), "the friend has not seen the lobby");
        assertEquals(1, view.applyAsInt("hall"));
        assertEquals(0, view.applyAsInt("attic"));
    }

    @Test
    @DisplayName("a party of one reads that rider's own counts, unchanged")
    void oneRiderIsUnchanged() {
        ToIntFunction<String> only = counts(Map.of("lobby", 2));
        assertSame(only, PortalRoomParty.lowestVisits(List.of(only)));
    }

    @Test
    @DisplayName("no riders means no view, so the roll ignores visit rules")
    void noRidersNoView() {
        assertNull(PortalRoomParty.lowestVisits(List.of()));
    }

    @Test
    @DisplayName("the own-books library is the nearest rider's who is due one")
    void leadIsNearestDue() {
        List<String> nearestFirst = List.of("nearest", "middle", "back");
        Set<String> due = Set.of("middle", "back");
        assertEquals("middle", PortalRoomParty.firstOr(nearestFirst, due::contains, "nearest"));
    }

    @Test
    @DisplayName("with nobody due, the room's authors are read against the nearest rider")
    void leadFallsBackToNearest() {
        assertEquals("nearest", PortalRoomParty.firstOr(List.of("nearest", "back"), rider -> false, "nearest"));
    }
}

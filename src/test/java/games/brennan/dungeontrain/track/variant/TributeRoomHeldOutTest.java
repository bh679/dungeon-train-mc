package games.brennan.dungeontrain.track.variant;

import games.brennan.dungeontrain.editor.TrackVariantGroupStore;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class TributeRoomHeldOutTest {

    @Test
    @DisplayName("tribute rooms leave the room roll and every other room keeps its place")
    void tributeRoomsHeldOut() {
        List<String> pool = List.of("gravityfalls", "gridpath", "tribute", "tribute_entrance", "house");
        assertEquals(List.of("gravityfalls", "gridpath", "house"), TrackVariantRegistry.heldOut(pool));
    }

    @Test
    @DisplayName("perks are launched: the portal room pool keeps its tribute rooms, as every other kind does")
    void launchedKeepsTributeRooms() {
        List<String> pool = List.of("a", "tribute");
        assertEquals(pool, TrackVariantRegistry.withoutHeldRooms(TrackKind.PORTAL_ROOM, pool));
        assertEquals(pool, TrackVariantRegistry.withoutHeldRooms(TrackKind.TUNNEL_SECTION, pool));
    }

    @Test
    @DisplayName("on the train the tribute room stands as itself, never as a room a player's own can start as")
    void tributeGroupIsNotDrawnByTheTrain() {
        TrackVariantGroup group = new TrackVariantGroup(0, List.of(new TrackVariantGroup.Member("treebute", 5)));
        TrackVariantGroupStore.injectForTesting(TrackKind.PORTAL_ROOM, "tribute", group);
        TrackVariantGroupStore.injectForTesting(TrackKind.PORTAL_ROOM, "house", group);
        try {
            assertTrue(TrackVariantRegistry.drawnGroup(TrackKind.PORTAL_ROOM, "tribute").isEmpty());
            assertEquals(group, TrackVariantRegistry.drawnGroup(TrackKind.PORTAL_ROOM, "house").orElseThrow());
        } finally {
            TrackVariantGroupStore.clearCache();
        }
    }
}

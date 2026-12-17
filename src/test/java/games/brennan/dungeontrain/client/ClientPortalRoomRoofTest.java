package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.net.PortalRoomDepthPacket;
import games.brennan.dungeontrain.net.PortalRoomSkyPacket;
import games.brennan.dungeontrain.portal.PortalRoomOccupancy;
import games.brennan.dungeontrain.portal.PortalRoomSky;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A camera over a dimensional carriage's roof is still in the carriage, whose box stays its own size. */
class ClientPortalRoomRoofTest {

    private static final PortalRoomDepthPacket STRUCTURE =
        new PortalRoomDepthPacket(-60, -61, -60, 60, -47, 60, 0, 130, 0);
    private static final double TOP = -47 + PortalRoomOccupancy.CAMERA_ROOF_MARGIN;

    @BeforeEach
    @AfterEach
    void clear() {
        ClientPortalRoomDepth.reset();
    }

    @Test
    @DisplayName("the roof counts as inside, up to the margin and over the footprint only")
    void roofCountsAsInside() {
        ClientPortalRoomDepth.update(STRUCTURE);
        assertTrue(ClientPortalRoomDepth.isInsideStructure(0, -45, 0));
        assertTrue(ClientPortalRoomDepth.isInsideStructure(0, TOP, 0));
        assertFalse(ClientPortalRoomDepth.isInsideStructure(0, TOP + 0.1, 0));
        assertFalse(ClientPortalRoomDepth.isInsideStructure(70, -45, 0));
        assertFalse(ClientPortalRoomDepth.isInsideStructure(0, -62, 0), "under the floor is unchanged");
    }

    @Test
    @DisplayName("the box handed to the minimap and the terrain cut does not grow")
    void boxKeepsItsSize() {
        ClientPortalRoomDepth.update(STRUCTURE);
        assertEquals(STRUCTURE, ClientPortalRoomDepth.structureAt(0, -45, 0));
    }

    @Test
    @DisplayName("no structure has no roof")
    void noneHasNoRoof() {
        assertFalse(ClientPortalRoomDepth.isInsideStructure(0, 1, 0));
    }

    @Test
    @DisplayName("a room's sky carries on over its roof; an editor plot's stops at its own box")
    void skyCarriesOverTheRoof() {
        ClientPortalRoomDepth.update(STRUCTURE);
        int day = PortalRoomSky.DAY.ordinal();
        PortalRoomSkyPacket room = PortalRoomSkyPacket.inWorld(-50, -60, -50, 50, -51, 50, day);
        assertTrue(ClientPortalRoomSky.covers(room, 0, -55, 0));
        assertTrue(ClientPortalRoomSky.covers(room, 0, -48, 0), "the gap over the ceiling");
        assertTrue(ClientPortalRoomSky.covers(room, 0, -45, 0));
        assertFalse(ClientPortalRoomSky.covers(room, 55, -45, 0));
        assertFalse(ClientPortalRoomSky.covers(room, 0, TOP + 0.1, 0));
        PortalRoomSkyPacket plot = PortalRoomSkyPacket.onPlot(-50, -60, -50, 50, -51, 50, day);
        assertFalse(ClientPortalRoomSky.covers(plot, 0, -45, 0));
    }
}

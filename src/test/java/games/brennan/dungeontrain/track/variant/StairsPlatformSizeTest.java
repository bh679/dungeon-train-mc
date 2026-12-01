package games.brennan.dungeontrain.track.variant;

import games.brennan.dungeontrain.portal.PortalRoomLayout;
import games.brennan.dungeontrain.portal.PortalRoomSizes;
import games.brennan.dungeontrain.train.CarriageDims;
import net.minecraft.core.Vec3i;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The stairs platform is the second free-size kind. These pin what it shares with the portal room
 * (a floor, a pending resize) and what it must not share (the portal room's bounds and size cache).
 */
final class StairsPlatformSizeTest {

    private static final CarriageDims DIMS = CarriageDims.DEFAULT;
    private static final TrackKind PLATFORM = TrackKind.ADJUNCT_STAIRS_PLATFORM;
    private static final String NAME = "test_platform";
    private static final Vec3i DEFAULT = new Vec3i(7, 4, 3);

    @BeforeEach
    void reset() {
        FreeSizeTemplates.forget(PLATFORM, NAME);
        PortalRoomSizes.forget(NAME);
    }

    @Test
    @DisplayName("The platform is free-size, with its default footprint as the floor")
    void floorIsDefault() {
        assertTrue(PLATFORM.freeSizeAboveFloor());
        assertEquals(DEFAULT, PLATFORM.dims(DIMS));
        assertEquals(DEFAULT, PLATFORM.minSize(DIMS));
        assertEquals(TrackKind.STAIRS_PLATFORM_MAX, PLATFORM.maxSize(DIMS));
    }

    @Test
    @DisplayName("Clamping holds a platform between its floor and the worldgen cap")
    void clampsToFloorAndCap() {
        assertEquals(DEFAULT, PLATFORM.clampSize(new Vec3i(1, 1, 1), DIMS));
        assertEquals(TrackKind.STAIRS_PLATFORM_MAX, PLATFORM.clampSize(new Vec3i(99, 99, 99), DIMS));
        assertEquals(new Vec3i(11, 5, 4), PLATFORM.clampSize(new Vec3i(11, 5, 4), DIMS));
    }

    @Test
    @DisplayName("The cap stays inside the decoration window either side of the stair chunk")
    void capFitsTheDecorationWindow() {
        // 7 either side of the column along X, 8 out from the corridor face on Z: both under a chunk.
        assertTrue((TrackKind.STAIRS_PLATFORM_MAX.getX() - 1) / 2 + 1 <= 16);
        assertTrue(TrackKind.STAIRS_PLATFORM_MAX.getZ() <= 16);
    }

    @Test
    @DisplayName("The portal room keeps its own floor, not its built-in footprint")
    void portalRoomFloorUnchanged() {
        assertEquals(PortalRoomLayout.minSize(DIMS), TrackKind.PORTAL_ROOM.minSize(DIMS));
    }

    @Test
    @DisplayName("A loaded platform must sit between floor and cap; a room only above its floor")
    void boundsMatchRules() {
        Vec3i floor = PLATFORM.minSize(DIMS);
        assertTrue(TrackVariantStore.boundsMatch(PLATFORM, DEFAULT, floor));
        assertTrue(TrackVariantStore.boundsMatch(PLATFORM, TrackKind.STAIRS_PLATFORM_MAX, floor));
        assertFalse(TrackVariantStore.boundsMatch(PLATFORM, new Vec3i(6, 4, 3), floor));
        assertFalse(TrackVariantStore.boundsMatch(PLATFORM, new Vec3i(16, 4, 3), floor));

        Vec3i roomFloor = TrackKind.PORTAL_ROOM.minSize(DIMS);
        Vec3i huge = new Vec3i(roomFloor.getX() + 200, roomFloor.getY(), roomFloor.getZ());
        assertTrue(TrackVariantStore.boundsMatch(TrackKind.PORTAL_ROOM, huge, roomFloor));
    }

    @Test
    @DisplayName("With nothing known, a platform is its default size")
    void unknownIsDefault() {
        assertEquals(DEFAULT, FreeSizeTemplates.sizeOf(PLATFORM, NAME, DIMS));
    }

    @Test
    @DisplayName("A pending platform resize is clamped and never leaks into portal room sizes")
    void pendingIsKeyedByKind() {
        FreeSizeTemplates.pending(PLATFORM, NAME, new Vec3i(40, 5, 4));
        assertEquals(new Vec3i(15, 5, 4), FreeSizeTemplates.sizeOf(PLATFORM, NAME, DIMS));
        assertTrue(FreeSizeTemplates.hasPending(PLATFORM, NAME));
        assertFalse(PortalRoomSizes.hasPending(NAME));
        assertEquals(PortalRoomLayout.builtInSize(DIMS), PortalRoomSizes.sizeOf(NAME, DIMS));
    }

    @Test
    @DisplayName("A save settles the size; revert and forget drop an unsaved one")
    void settleRevertForget() {
        FreeSizeTemplates.pending(PLATFORM, NAME, new Vec3i(9, 4, 3));
        FreeSizeTemplates.settle(PLATFORM, NAME, new Vec3i(9, 4, 3));
        assertFalse(FreeSizeTemplates.hasPending(PLATFORM, NAME));
        assertEquals(new Vec3i(9, 4, 3), FreeSizeTemplates.sizeOf(PLATFORM, NAME, DIMS));

        FreeSizeTemplates.pending(PLATFORM, NAME, new Vec3i(12, 4, 3));
        FreeSizeTemplates.revert(PLATFORM, NAME);
        assertEquals(new Vec3i(9, 4, 3), FreeSizeTemplates.sizeOf(PLATFORM, NAME, DIMS));

        FreeSizeTemplates.forget(PLATFORM, NAME);
        assertEquals(DEFAULT, FreeSizeTemplates.sizeOf(PLATFORM, NAME, DIMS));
    }

    @Test
    @DisplayName("A fixed-size kind answers its own dims and ignores pending")
    void fixedKindIgnored() {
        FreeSizeTemplates.pending(TrackKind.ADJUNCT_STAIRS, NAME, new Vec3i(9, 9, 9));
        assertEquals(TrackKind.ADJUNCT_STAIRS.dims(DIMS), FreeSizeTemplates.sizeOf(TrackKind.ADJUNCT_STAIRS, NAME, DIMS));
    }
}

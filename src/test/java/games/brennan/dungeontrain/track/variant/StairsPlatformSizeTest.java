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
    @DisplayName("The platform is free-size: 7x4x3 to start, 3x2x3 to 32x16x32")
    void limits() {
        assertTrue(PLATFORM.freeSizeAboveFloor());
        assertEquals(DEFAULT, PLATFORM.dims(DIMS));
        assertEquals(new Vec3i(3, 2, 3), PLATFORM.minSize(DIMS));
        assertEquals(new Vec3i(32, 16, 32), PLATFORM.maxSize(DIMS));
    }

    @Test
    @DisplayName("Clamping holds a platform between its floor and the worldgen cap")
    void clampsToFloorAndCap() {
        assertEquals(TrackKind.STAIRS_PLATFORM_MIN, PLATFORM.clampSize(new Vec3i(1, 1, 1), DIMS));
        assertEquals(TrackKind.STAIRS_PLATFORM_MAX, PLATFORM.clampSize(new Vec3i(99, 99, 99), DIMS));
        assertEquals(new Vec3i(11, 5, 4), PLATFORM.clampSize(new Vec3i(11, 5, 4), DIMS));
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
        assertTrue(TrackVariantStore.boundsMatch(PLATFORM, new Vec3i(3, 2, 3), floor));
        assertFalse(TrackVariantStore.boundsMatch(PLATFORM, new Vec3i(2, 4, 3), floor));
        assertFalse(TrackVariantStore.boundsMatch(PLATFORM, new Vec3i(33, 4, 3), floor));
        assertFalse(TrackVariantStore.boundsMatch(PLATFORM, new Vec3i(7, 17, 3), floor));
        // 0x0x0 is the "nothing" variant.
        assertTrue(TrackVariantStore.boundsMatch(PLATFORM, Vec3i.ZERO, floor));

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
        assertEquals(new Vec3i(32, 5, 4), FreeSizeTemplates.sizeOf(PLATFORM, NAME, DIMS));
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

    @Test
    @DisplayName("A 0x0x0 nothing variant stays empty rather than clamping up to the floor")
    void nothingStaysEmpty() {
        FreeSizeTemplates.pending(PLATFORM, NAME, Vec3i.ZERO);
        assertEquals(Vec3i.ZERO, FreeSizeTemplates.sizeOf(PLATFORM, NAME, DIMS));
    }
}

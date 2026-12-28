package games.brennan.dungeontrain.portal;

import games.brennan.dungeontrain.event.PortalCarriageEvents;
import games.brennan.dungeontrain.train.CarriageDims;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What light plants grow by under each room sky, and where in a room it reaches. */
final class PortalRoomGrowthLightTest {

    /** What a plant asks for before it grows. */
    private static final int ENOUGH = 9;
    /** {@code Level#getSkyDarken} at midnight. */
    private static final int MIDNIGHT = 11;

    private static final CarriageDims DIMS = CarriageDims.DEFAULT;
    private static final PortalCarriageLayout LAYOUT = PortalCarriageBuilder.layoutFor(DIMS, PortalCorridorKind.DEFAULT);
    private static final Vec3i ROOM = new Vec3i(11, PortalRoomLayout.minHeight(DIMS) + 6,
        PortalRoomLayout.minWidth(DIMS) + 6);

    private static PortalStructure plainRoom() {
        return new PortalStructure(new BlockPos(100, -40, 8), "default", ROOM, PortalRoomSettings.DEFAULT,
            PortalRoomTiling.base(), PortalExitCopies.NONE, PortalRoomTiling.Tile.BASE, PortalCorridorKind.DEFAULT);
    }

    @Test
    @DisplayName("Daylight is noon whatever the time")
    void dayIsAlwaysFullSun() {
        assertEquals(15, PortalRoomSky.DAY.growthLight(0));
        assertEquals(15, PortalRoomSky.DAY.growthLight(MIDNIGHT));
    }

    @Test
    @DisplayName("Day/Night grows by day, and at night only what ignores the time")
    void cycleFollowsTheClock() {
        assertTrue(PortalRoomSky.CYCLE.growthLight(0) >= ENOUGH);
        assertTrue(PortalRoomSky.CYCLE.growthLight(MIDNIGHT) < ENOUGH);
    }

    @ParameterizedTest
    @EnumSource(value = PortalRoomSky.class, names = {"DAY", "CYCLE"}, mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("No other sky grows anything")
    void otherSkiesGiveNothing(PortalRoomSky sky) {
        assertFalse(sky.growsPlants());
        assertEquals(0, sky.growthLight(0));
    }

    @Test
    @DisplayName("The lit box is the room itself: every corner in, one block past each face out")
    void litBoxIsTheRoom() {
        PortalStructure room = plainRoom();
        BoundingBox lit = PortalCarriageEvents.skyBox(DIMS, LAYOUT, room);
        BlockPos min = room.roomOrigin(DIMS, LAYOUT);
        BlockPos max = min.offset(ROOM.getX() - 1, ROOM.getY() - 1, ROOM.getZ() - 1);
        assertTrue(lit.isInside(min));
        assertTrue(lit.isInside(max));
        assertFalse(lit.isInside(min.west()));
        assertFalse(lit.isInside(min.below()));
        assertFalse(lit.isInside(min.north()));
        assertFalse(lit.isInside(max.east()));
        assertFalse(lit.isInside(max.above()));
        assertFalse(lit.isInside(max.south()));
    }
}

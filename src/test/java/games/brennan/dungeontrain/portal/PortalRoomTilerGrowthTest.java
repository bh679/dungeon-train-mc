package games.brennan.dungeontrain.portal;

import games.brennan.dungeontrain.portal.PortalRoomTiling.Tile;
import games.brennan.dungeontrain.train.CarriageDims;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * How far an endless room may grow before another pair is in its way.
 *
 * <p>The bug this guards (F09M6DEK): an endless room was refused copies only where a copy's own box
 * landed on another pair, so it grew in the rows either side and wrapped around that pair. The fog
 * covers the rectangle of copies standing, so the other room — Endless Open, walls gone — stood in
 * plain sight in the middle of it. Geometry below is the report's: the room at x=3019 on lane
 * y=-62, the other pair 91 blocks back on the same lane.</p>
 */
class PortalRoomTilerGrowthTest {

    private static final CarriageDims DIMS = CarriageDims.DEFAULT;
    private static final int LANE_FLOOR = -62;
    private static final PortalStructure ROOM = new PortalStructure(
        new BlockPos(3019, LANE_FLOOR, 0), "default", PortalRoomLayout.builtInSize(DIMS),
        PortalRoomSettings.parse("endless_repetition/dynamic"), PortalRoomTiling.base());

    /** The other pair's footprint as footprintOf measures it: a row under the floor, one over the top. */
    private static BoundingBox otherClaim(int laneFloor) {
        return new BoundingBox(2925, laneFloor - 1, -2, 2970, laneFloor + 8, 12);
    }

    private static PortalCarriageLayout layout() {
        return PortalCarriageBuilder.layoutFor(DIMS, ROOM.kind());
    }

    /** The tile whose own box reaches back to {@code worldX}. */
    private static int tileXReaching(int worldX) {
        int originX = ROOM.roomOrigin(DIMS, layout()).getX();
        return Math.floorDiv(worldX - originX, ROOM.roomLength());
    }

    /** A copy's own box, the one the old check tested alone. */
    private static BoundingBox ownBox(Tile tile) {
        BlockPos origin = ROOM.tileOrigin(DIMS, layout(), tile);
        Vec3i size = ROOM.roomSize();
        return new BoundingBox(origin.getX() - 1, origin.getY(), origin.getZ() - 1,
            origin.getX() + size.getX(), origin.getY() + size.getY(), origin.getZ() + size.getZ());
    }

    @Test
    @DisplayName("A copy in a row beside the other pair is refused once the room would span past it")
    void growingAroundAnotherPairIsRefused() {
        // Two rows over from the other pair, so this copy's own box is clear of it — which is exactly
        // why the old test let it through.
        Tile beside = new Tile(tileXReaching(2940), 2);
        assertFalse(ownBox(beside).intersects(otherClaim(LANE_FLOOR)),
            "precondition: the copy itself does not touch the other pair");
        assertTrue(PortalRoomTiler.growthConflicts(
            PortalRoomTiler.grownTiledArea(DIMS, ROOM, beside), otherClaim(LANE_FLOOR)));
    }

    @Test
    @DisplayName("A copy that lands on the other pair is still refused")
    void landingOnAnotherPairIsRefused() {
        Tile onTop = new Tile(tileXReaching(2950), 0);
        assertTrue(PortalRoomTiler.growthConflicts(
            PortalRoomTiler.grownTiledArea(DIMS, ROOM, onTop), otherClaim(LANE_FLOOR)));
    }

    @Test
    @DisplayName("Growth away from the other pair, ahead or sideways, is allowed")
    void growingAwayIsAllowed() {
        assertFalse(PortalRoomTiler.growthConflicts(
            PortalRoomTiler.grownTiledArea(DIMS, ROOM, new Tile(3, 0)), otherClaim(LANE_FLOOR)));
        assertFalse(PortalRoomTiler.growthConflicts(
            PortalRoomTiler.grownTiledArea(DIMS, ROOM, new Tile(0, 4)), otherClaim(LANE_FLOOR)));
        assertFalse(PortalRoomTiler.growthConflicts(
            PortalRoomTiler.grownTiledArea(DIMS, ROOM, new Tile(-2, -3)), otherClaim(LANE_FLOOR)));
    }

    @Test
    @DisplayName("A pair in the lane above never stops the room growing under it")
    void neighbouringLaneDoesNotBlock() {
        int laneAbove = LANE_FLOOR + PortalTwinLanes.laneHeight(ROOM.roomSize().getY());
        assertFalse(PortalRoomTiler.growthConflicts(
            PortalRoomTiler.grownTiledArea(DIMS, ROOM, new Tile(tileXReaching(2950), 0)),
            otherClaim(laneAbove)));
    }
}

package games.brennan.dungeontrain.tribute;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where a block moved out of a chest's place goes, in a room the size of the real one with its floor at y 2. */
class TributeRoomSpotTest {

    private static final BoundingBox ROOM = new BoundingBox(0, 0, 0, 10, 10, 12);
    /** The chest's place: where the block is moved from, so the goal, and never the answer. */
    private static final BlockPos PLACE = new BlockPos(5, 3, 11);
    private static final List<Vec3i> DOOR = List.of(Vec3i.ZERO, new Vec3i(0, 1, 0));

    private final Set<BlockPos> solid = new HashSet<>();
    private final Set<BlockPos> inTheWay = new HashSet<>();
    private Predicate<BlockPos> stays = p -> true;

    private void fill(int y0, int y1) {
        BlockPos.betweenClosed(0, y0, 0, 10, y1, 12).forEach(p -> solid.add(p.immutable()));
    }

    private Optional<BlockPos> find(List<Vec3i> shape) {
        return TributeRoomSpot.find(ROOM, new TributeRoomSpot.Cells(p -> !solid.contains(p), solid::contains, stays,
            PLACE::equals, inTheWay::contains), PLACE, shape);
    }

    @Test
    void goesNextDoorOnTheFloorAndNotInFrontOfTheChest() {
        fill(0, 2);
        inTheWay.add(PLACE.north());
        assertEquals(Optional.of(PLACE.west()), find(TributeRoomSpot.SINGLE));
        solid.add(PLACE.west());
        assertEquals(Optional.of(PLACE.east()), find(TributeRoomSpot.SINGLE));
    }

    @Test
    void neverGoesOnTopOfTheChestWhileThereIsAFloorElsewhere() {
        fill(0, 2);
        solid.add(PLACE); // the block being moved, still there while its spot is looked for
        inTheWay.add(PLACE.north());
        solid.add(PLACE.west());
        solid.add(PLACE.east());
        assertEquals(2.0, find(TributeRoomSpot.SINGLE).orElseThrow().distSqr(PLACE));
        assertTrue(find(TributeRoomSpot.SINGLE).orElseThrow().getX() != PLACE.getX());
    }

    @Test
    void goesWhereItHoldsOn() {
        fill(0, 2);
        BlockPos soil = new BlockPos(2, 3, 4);
        stays = soil::equals;
        assertEquals(Optional.of(soil), find(TributeRoomSpot.SINGLE));
    }

    @Test
    void aDoorNeedsBothItsCells() {
        fill(0, 2);
        inTheWay.add(PLACE.north());
        solid.add(PLACE.west().above());
        assertEquals(Optional.of(PLACE.east()), find(DOOR));
    }

    @Test
    void aRoomWithNoFloorStillGivesACell() {
        assertEquals(1.0, find(TributeRoomSpot.SINGLE).orElseThrow().distSqr(PLACE));
    }

    @Test
    void usesTheOutermostLayerOnlyWhenNothingElseIsFree() {
        fill(0, 10);
        BlockPos wall = new BlockPos(0, 3, 6);
        solid.remove(wall);
        assertEquals(Optional.of(wall), find(TributeRoomSpot.SINGLE));
    }

    @Test
    void neverReplacesABlockOrTakesTheChestsPlace() {
        fill(0, 10);
        solid.remove(PLACE);
        assertTrue(find(TributeRoomSpot.SINGLE).isEmpty());
    }
}

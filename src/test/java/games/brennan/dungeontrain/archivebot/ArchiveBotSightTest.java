package games.brennan.dungeontrain.archivebot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** No books through walls, and a chiselled bookshelf only from its books side. */
class ArchiveBotSightTest {

    private static final BlockPos SHELF = BlockPos.ZERO;
    /** Eye four blocks east of the shelf, at the shelf's middle height. */
    private static final Vec3 EAST_EYE = new Vec3(4.5, 0.6, 0.5);

    /** Full solid cubes at {@code walls}. */
    private static ArchiveBotSight.Blocker walls(Set<BlockPos> walls) {
        return (cell, from, to) -> walls.contains(cell);
    }

    private static Set<BlockPos> wallAtX(int x, int zFrom, int zTo) {
        Set<BlockPos> set = new HashSet<>();
        for (int y = -2; y <= 2; y++) {
            for (int z = zFrom; z <= zTo; z++) set.add(new BlockPos(x, y, z));
        }
        return set;
    }

    @Test
    void seesAShelfInTheOpen() {
        Direction face = ArchiveBotSight.seenFace(EAST_EYE, SHELF,
            ArchiveBotSight.facesToward(SHELF, EAST_EYE), walls(Set.of()));
        assertEquals(Direction.EAST, face);
    }

    @Test
    void doesNotSeeAShelfBehindAWall() {
        Direction face = ArchiveBotSight.seenFace(EAST_EYE, SHELF,
            ArchiveBotSight.facesToward(SHELF, EAST_EYE), walls(wallAtX(2, -3, 3)));
        assertNull(face);
    }

    @Test
    void seesAShelfFlushInAWall() {
        // The shelf is one brick of a wall along x = 0: its neighbours never hide its own face.
        Set<BlockPos> wall = wallAtX(0, -3, 3);
        wall.remove(SHELF);
        Vec3 eye = new Vec3(3.5, 0.6, 2.5);
        Direction face = ArchiveBotSight.seenFace(eye, SHELF, ArchiveBotSight.facesToward(SHELF, eye), walls(wall));
        assertEquals(Direction.EAST, face);
    }

    @Test
    void seesAShelfPeekingPastAPillarByItsCorner() {
        // A pillar hides the face centre but not all of the face.
        Set<BlockPos> pillar = Set.of(new BlockPos(2, 0, 0));
        Vec3 eye = new Vec3(4.5, 0.5, 0.5);
        assertTrue(ArchiveBotSight.clear(eye, new Vec3(1.001, 0.5, 0.5), SHELF, walls(Set.of())));
        assertFalse(ArchiveBotSight.clear(eye, new Vec3(1.001, 0.5, 0.5), SHELF, walls(pillar)));
        Vec3 high = new Vec3(4.5, 1.6, 0.5);
        assertEquals(Direction.EAST, ArchiveBotSight.seenFace(high, SHELF,
            List.of(Direction.EAST), walls(pillar)));
    }

    @Test
    void chiseledShelfOnlyFromItsFront() {
        // Books face east: seen from the east, never from the west, nor level with the front plane.
        Vec3 west = new Vec3(-3.5, 0.6, 0.5);
        Vec3 inPlane = new Vec3(1.0, 0.6, 3.5);
        assertTrue(ArchiveBotSight.inFront(SHELF, Direction.EAST, EAST_EYE));
        assertFalse(ArchiveBotSight.inFront(SHELF, Direction.EAST, west));
        assertFalse(ArchiveBotSight.inFront(SHELF, Direction.EAST, inPlane));
        List<Direction> front = List.of(Direction.EAST);
        assertEquals(Direction.EAST, ArchiveBotSight.seenFace(EAST_EYE, SHELF, front, walls(Set.of())));
        assertNull(ArchiveBotSight.seenFace(west, SHELF, front, walls(Set.of())));
        assertNull(ArchiveBotSight.seenFace(new Vec3(0.5, 0.6, 4.5), SHELF, front, walls(Set.of())));
    }

    @Test
    void onlyFacesOnTheEyesSideCount() {
        assertEquals(List.of(Direction.EAST), ArchiveBotSight.facesToward(SHELF, EAST_EYE));
        assertEquals(Set.of(Direction.UP, Direction.SOUTH, Direction.WEST),
            Set.copyOf(ArchiveBotSight.facesToward(SHELF, new Vec3(-2, 3, 4))));
        assertTrue(ArchiveBotSight.facesToward(SHELF, new Vec3(0.5, 0.5, 0.5)).isEmpty());
    }

    @Test
    void facePointsSitJustOutsideTheFace() {
        for (Vec3 p : ArchiveBotSight.facePoints(SHELF, Direction.NORTH)) {
            assertTrue(p.z < 0 && p.z > -0.01, "z " + p.z);
            assertTrue(p.x > 0 && p.x < 1 && p.y > 0 && p.y < 1);
        }
        assertEquals(5, ArchiveBotSight.facePoints(SHELF, Direction.UP).size());
    }

    @Test
    void gridWalkVisitsEveryCellInOrder() {
        List<BlockPos> straight = ArchiveBotSight.cellsBetween(new Vec3(0.5, 0.5, 0.5), new Vec3(3.5, 0.5, 0.5));
        assertEquals(List.of(new BlockPos(0, 0, 0), new BlockPos(1, 0, 0), new BlockPos(2, 0, 0),
            new BlockPos(3, 0, 0)), straight);
        List<BlockPos> diagonal = ArchiveBotSight.cellsBetween(new Vec3(0.5, 0.2, 0.5), new Vec3(-2.5, 1.8, 2.5));
        assertEquals(new BlockPos(0, 0, 0), diagonal.get(0));
        assertEquals(new BlockPos(-3, 1, 2), diagonal.get(diagonal.size() - 1));
        for (int i = 1; i < diagonal.size(); i++) {
            assertEquals(1, diagonal.get(i).distManhattan(diagonal.get(i - 1)), "steps one face at a time");
        }
    }

    @Test
    void tooLongARayIsBlocked() {
        assertFalse(ArchiveBotSight.clear(Vec3.ZERO, new Vec3(200, 0, 0), null, walls(Set.of())));
    }
}

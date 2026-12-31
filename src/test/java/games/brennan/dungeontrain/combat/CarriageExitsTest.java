package games.brennan.dungeontrain.combat;

import games.brennan.dungeontrain.combat.CarriageExits.Exit;
import games.brennan.dungeontrain.train.CarriageDims;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tests for {@link CarriageExits}: which exit goes first, what fills it, and who it would shut out. */
final class CarriageExitsTest {

    private static final CarriageDims DIMS = CarriageDims.DEFAULT; // 9 x 7 x 7
    private static final BlockPos ORIGIN = new BlockPos(100, 50, 20);
    private static final BlockPos LOW = new BlockPos(100, 51, 23);
    private static final BlockPos HIGH = new BlockPos(108, 51, 23);

    @Test
    @DisplayName("the end the player came from goes first, whichever way they travel")
    void wayBackFirst() {
        assertEquals(List.of(LOW, HIGH), doors(1, 107));
        assertEquals(List.of(HIGH, LOW), doors(-1, 101));
    }

    @Test
    @DisplayName("before they have travelled, the nearer end goes first")
    void nearerEndAtTheStart() {
        assertEquals(List.of(LOW, HIGH), doors(0, 101));
        assertEquals(List.of(HIGH, LOW), doors(0, 107));
    }

    private static List<BlockPos> doors(int direction, double playerX) {
        return CarriageExits.inOrder(ORIGIN, DIMS, direction, playerX).stream().map(Exit::door).toList();
    }

    @Test
    @DisplayName("carriages of a group are counted from the first; the open pads are none of them")
    void slots() {
        assertEquals(-1, CarriageExits.slotAt(104.9, 100, 5, 9, 3));
        assertEquals(0, CarriageExits.slotAt(105, 100, 5, 9, 3));
        assertEquals(1, CarriageExits.slotAt(114, 100, 5, 9, 3));
        assertEquals(2, CarriageExits.slotAt(131.9, 100, 5, 9, 3));
        assertEquals(-1, CarriageExits.slotAt(132, 100, 5, 9, 3));
    }

    @Test
    @DisplayName("on the roof or beside the carriage is not inside it")
    void inside() {
        assertTrue(CarriageExits.inside(new Vec3(104, 51, 23), ORIGIN, DIMS));
        assertFalse(CarriageExits.inside(new Vec3(104, 57, 23), ORIGIN, DIMS));
        assertFalse(CarriageExits.inside(new Vec3(104, 51, 27), ORIGIN, DIMS));
    }

    @Test
    @DisplayName("an open doorway is filled itself")
    void openDoorway() {
        assertEquals(LOW, fill(walls(LOW), Set.of()));
    }

    @Test
    @DisplayName("a doorway with a door in it is filled just inside")
    void doorInTheWay() {
        Set<BlockPos> solid = walls(LOW);
        solid.addAll(Set.of(LOW, LOW.above()));
        assertEquals(LOW.east(), fill(solid, Set.of(LOW, LOW.above())));
    }

    @Test
    @DisplayName("half filled is finished; filled, or filled just inside, is left alone")
    void alreadyFilled() {
        Set<BlockPos> half = walls(LOW);
        half.add(LOW);
        assertEquals(LOW, fill(half, Set.of()));
        half.add(LOW.above());
        assertNull(fill(half, Set.of()));
        Set<BlockPos> behindDoor = walls(LOW);
        behindDoor.addAll(Set.of(LOW, LOW.above(), LOW.east(), LOW.east().above()));
        assertNull(fill(behindDoor, Set.of(LOW, LOW.above())));
    }

    @Test
    @DisplayName("an open end with no wall beside it is no doorway")
    void noWalls() {
        assertNull(fill(new HashSet<>(), Set.of()));
        Set<BlockPos> oneSide = walls(LOW);
        oneSide.remove(LOW.north().above());
        assertNull(fill(oneSide, Set.of()));
    }

    private static BlockPos fill(Set<BlockPos> solid, Set<BlockPos> doors) {
        return CarriageExits.columnToFill(new Exit(LOW, 1), solid::contains, c -> !solid.contains(c), doors::contains);
    }

    private static Set<BlockPos> walls(BlockPos door) {
        return new HashSet<>(List.of(door.north(), door.north().above(), door.south(), door.south().above()));
    }

    @Test
    @DisplayName("a straight walk needs a floor all the way and nothing in it")
    void clearWalk() {
        Set<BlockPos> floor = new HashSet<>();
        for (int x = 100; x <= 108; x++) for (int z = 20; z <= 26; z++) floor.add(new BlockPos(x, 50, z));
        Vec3 from = new Vec3(106.5, 51, 24.5);
        BlockPos to = LOW.offset(2, 0, 0);
        assertTrue(CarriageExits.clearWalk(from, to, floor::contains));
        Set<BlockPos> hole = new HashSet<>(floor);
        hole.remove(new BlockPos(104, 50, 24));
        hole.remove(new BlockPos(104, 50, 23));
        assertFalse(CarriageExits.clearWalk(from, to, hole::contains));
        Set<BlockPos> table = new HashSet<>(floor);
        table.add(new BlockPos(104, 51, 24));
        table.add(new BlockPos(104, 51, 23));
        assertFalse(CarriageExits.clearWalk(from, to, table::contains));
    }

    @Test
    @DisplayName("past an exit or standing in it counts as shut out; inside does not")
    void beyond() {
        assertTrue(CarriageExits.beyond(99.5, LOW, 1));
        assertTrue(CarriageExits.beyond(100.5, LOW, 1));
        assertFalse(CarriageExits.beyond(101.0, LOW, 1));
        assertTrue(CarriageExits.beyond(109.5, HIGH, -1));
        assertTrue(CarriageExits.beyond(108.5, HIGH, -1));
        assertFalse(CarriageExits.beyond(107.9, HIGH, -1));
    }
}

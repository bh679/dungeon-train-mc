package games.brennan.dungeontrain.combat;

import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.CarriageDoorCells;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.function.Predicate;

/**
 * The two ways out of one enclosed carriage: which one a player would take back, and which cells shut it.
 * Everything here is in the carriage's own frame and reads blocks only through the predicates it is given.
 */
final class CarriageExits {

    /** One end doorway. {@code door} is its lower cell; {@code inward} is +1 or -1 along X, into the carriage. */
    record Exit(BlockPos door, int inward) {

        /** The doorway itself, then the space just inside it, for a doorway that has a door in it. */
        List<BlockPos> columns() {
            return List.of(door, door.offset(inward, 0, 0));
        }
    }

    private static final double WALK_SAMPLE = 0.4;
    private static final double HALF_WIDTH = 0.3;

    private CarriageExits() {}

    /** Which carriage of a group {@code x} is in, counted from 0, or -1 over the open pads or past the ends. */
    static int slotAt(double x, int groupOriginX, int padLength, int carriageLength, int groupSize) {
        int slot = (int) Math.floor((x - groupOriginX - padLength) / carriageLength);
        return slot >= 0 && slot < groupSize ? slot : -1;
    }

    /** Whether {@code at} is inside the carriage box starting at {@code origin}: not on its roof or beside it. */
    static boolean inside(Vec3 at, BlockPos origin, CarriageDims dims) {
        return at.x >= origin.getX() && at.x < origin.getX() + dims.length()
                && at.y >= origin.getY() && at.y < origin.getY() + dims.height()
                && at.z >= origin.getZ() && at.z < origin.getZ() + dims.width();
    }

    /**
     * Both exits, the one to shut first in front: the end the player came from.
     *
     * @param travelDirection the way they have travelled this life, +1 or -1 along X; 0 = not yet, so the nearer end
     */
    static List<Exit> inOrder(BlockPos origin, CarriageDims dims, int travelDirection, double playerX) {
        List<BlockPos> doors = CarriageDoorCells.doorBases(origin, dims);
        Exit low = new Exit(doors.get(0), 1);
        Exit high = new Exit(doors.get(1), -1);
        boolean lowFirst = travelDirection != 0 ? travelDirection > 0
                : playerX < origin.getX() + dims.length() / 2.0;
        return lowFirst ? List.of(low, high) : List.of(high, low);
    }

    /**
     * The lower cell of the column to fill to shut {@code exit}, or null when it is shut already, is no doorway
     * (no wall beside it) or can't be filled.
     *
     * @param solid stops a player walking through
     * @param free  a block can go there
     * @param door  holds a door: it stops nobody, and leaves no room in its own cell
     */
    static BlockPos columnToFill(Exit exit, Predicate<BlockPos> solid, Predicate<BlockPos> free,
                                 Predicate<BlockPos> door) {
        if (!hasWalls(exit.door(), solid)) return null;
        for (BlockPos column : exit.columns()) {
            if (!door.test(column) && shut(column, solid)) return null;
        }
        for (BlockPos column : exit.columns()) {
            if (door.test(column)) continue;
            if (fillable(column, solid, free) && fillable(column.above(), solid, free)) return column;
        }
        return null;
    }

    /** Both cells of {@code column} stop a player. */
    static boolean shut(BlockPos column, Predicate<BlockPos> solid) {
        return solid.test(column) && solid.test(column.above());
    }

    private static boolean fillable(BlockPos cell, Predicate<BlockPos> solid, Predicate<BlockPos> free) {
        return solid.test(cell) || free.test(cell);
    }

    private static boolean hasWalls(BlockPos door, Predicate<BlockPos> solid) {
        return shut(door.north(), solid) && shut(door.south(), solid);
    }

    /** Whether a mob can walk in a straight line from {@code from} to {@code to}: level floor, room for two blocks. */
    static boolean clearWalk(Vec3 from, BlockPos to, Predicate<BlockPos> solid) {
        double dx = to.getX() + 0.5 - from.x, dz = to.getZ() + 0.5 - from.z;
        int steps = Math.max(1, (int) Math.ceil(Math.sqrt(dx * dx + dz * dz) / WALK_SAMPLE));
        for (int i = 0; i <= steps; i++) {
            double x = from.x + dx * i / steps, z = from.z + dz * i / steps;
            for (double side : new double[]{-HALF_WIDTH, HALF_WIDTH}) {
                BlockPos cell = BlockPos.containing(x + side, to.getY(), z + side);
                if (solid.test(cell) || solid.test(cell.above()) || !solid.test(cell.below())) return false;
            }
        }
        return true;
    }

    /** Whether somebody at {@code x} would be shut out by filling {@code column}, or stands in it. */
    static boolean beyond(double x, BlockPos column, int inward) {
        return inward > 0 ? x < column.getX() + 1 : x > column.getX();
    }
}

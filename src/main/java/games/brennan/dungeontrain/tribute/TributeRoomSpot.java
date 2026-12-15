package games.brennan.dungeontrain.tribute;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Where in a tribute room something can be put down ({@link TributeRoomChests}): a block moved out of a
 * chest's place, or a chest with no place of its own. Pure: the room is only what {@link Cells} says of it.
 *
 * <p>The nearest to the goal of the first kind there is: a floor cell a player can get at; any empty cell
 * the thing can stay in; any empty cell at all. Never a cell that holds anything, nor one the arriving
 * player stands in, so only a room with no empty space gives nothing.</p>
 */
final class TributeRoomSpot {

    /**
     * What the search asks of a room's cells.
     *
     * @param empty     the cell holds nothing
     * @param sturdyTop a block stands on this one as on a floor
     * @param stays     the thing being put down holds on in this cell (a torch has its wall, a flower its soil)
     * @param never     never used: a chest's own place, or where the arriving player's body is
     * @param inTheWay  blocks the way to a chest: not used while there is elsewhere
     */
    record Cells(Predicate<BlockPos> empty, Predicate<BlockPos> sturdyTop, Predicate<BlockPos> stays,
                 Predicate<BlockPos> never, Predicate<BlockPos> inTheWay) {}

    /** A thing one block big. */
    static final List<Vec3i> SINGLE = List.of(Vec3i.ZERO);

    private TributeRoomSpot() {}

    /** The cell for the first block of a thing that fills {@code shape}, offsets from that block. */
    static Optional<BlockPos> find(BoundingBox room, Cells cells, BlockPos goal, List<Vec3i> shape) {
        // The outermost layer is the walls and the doorways through them.
        BoundingBox inside = room.inflatedBy(-1);
        return nearest(inside, goal, shape, p -> free(cells, p) && !cells.inTheWay().test(p),
                p -> cells.stays().test(p) && floor(cells, p.below()) && reachable(cells, p))
            .or(() -> nearest(inside, goal, shape, p -> free(cells, p), cells.stays()))
            .or(() -> nearest(inside, goal, shape, p -> free(cells, p), p -> true))
            .or(() -> nearest(room, goal, shape, p -> free(cells, p), p -> true));
    }

    private static boolean free(Cells cells, BlockPos pos) {
        return cells.empty().test(pos) && !cells.never().test(pos);
    }

    /** A chest's own place is no floor, whatever stands there now: a chest is about to. */
    private static boolean floor(Cells cells, BlockPos pos) {
        return cells.sturdyTop().test(pos) && !cells.never().test(pos);
    }

    private static boolean reachable(Cells cells, BlockPos pos) {
        return Direction.Plane.HORIZONTAL.stream().anyMatch(d -> cells.empty().test(pos.relative(d)));
    }

    /** {@code each} of every cell of the thing, {@code first} of its first. Ties go by position, so a room always answers the same. */
    private static Optional<BlockPos> nearest(BoundingBox box, BlockPos goal, List<Vec3i> shape,
                                              Predicate<BlockPos> each, Predicate<BlockPos> first) {
        return BlockPos.betweenClosedStream(box).map(BlockPos::immutable)
            .filter(p -> shape.stream().map(p::offset).allMatch(c -> box.isInside(c) && each.test(c)) && first.test(p))
            .min(Comparator.<BlockPos>comparingDouble(p -> p.distSqr(goal)).thenComparing(Comparator.naturalOrder()));
    }
}

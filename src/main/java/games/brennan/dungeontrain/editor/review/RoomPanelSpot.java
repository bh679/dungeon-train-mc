package games.brennan.dungeontrain.editor.review;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Which cell of a dimensional room its entrance panel hangs in.
 *
 * <p>A player arrives standing in the entry doorway, looking along {@code +X} through an opening one block
 * wide. No wall in front of them faces them: the wall that holds the doorway is level with them, and the
 * room's own wall shows only its edges. So the panel stands free in the room, beside the way in, in the
 * nearest cell where the opening shows all of it. Past a wall one block thick that is further in and nearer
 * the middle than it is on open ground.</p>
 */
final class RoomPanelSpot {

    /** What the choice has to know of the world. */
    interface World {
        /** Whether no block reaches into {@code box}. */
        boolean isFree(AABB box);

        /** Whether nothing stands between two points. */
        boolean sees(Vec3 from, Vec3 to);
    }

    /** Half the panel's size in blocks, at the scale panels are drawn unless the player changes it. */
    static final double HALF_W = 0.56;
    static final double HALF_H = 0.47;
    private static final double HALF_DEPTH = 0.02;
    /** A standing player's eyes above their feet. */
    private static final double EYES = 1.62;

    /** Cells above the one they stand in: level with their eyes, or over rising ground. */
    private static final int[] UP = {1, 2};
    /** Blocks ahead of them. Nearer hides the room, further is hard to read. */
    private static final int NEAREST = 3;
    private static final int FURTHEST = 7;
    /** Blocks beside the doorway line, left first. Never on it, so the way in stays clear. */
    private static final int[] SIDES = {-2, -1, 1, 2};

    private RoomPanelSpot() {}

    /** The cell that shows most of the panel, the first of equals. */
    static BlockPos choose(BlockPos arrival, World world) {
        Vec3 eye = Vec3.atBottomCenterOf(arrival).add(0, EYES, 0);
        BlockPos best = arrival.offset(NEAREST, UP[0], SIDES[0]);
        int bestSeen = -1;
        for (BlockPos cell : cells(arrival)) {
            if (!isFree(cell, world)) continue;
            List<Vec3> points = points(cell);
            int seen = (int) points.stream().filter(point -> world.sees(eye, point)).count();
            if (seen == points.size()) return cell;
            if (seen > bestSeen) {
                best = cell;
                bestSeen = seen;
            }
        }
        return best;
    }

    /** Whether a panel already hanging in {@code cell} may stay: it is a spot of this arrival, and still free. */
    static boolean mayStay(BlockPos cell, BlockPos arrival, World world) {
        return cells(arrival).contains(cell) && isFree(cell, world);
    }

    private static List<BlockPos> cells(BlockPos arrival) {
        List<BlockPos> cells = new ArrayList<>();
        for (int up : UP) {
            for (int ahead = NEAREST; ahead <= FURTHEST; ahead++) {
                for (int side : SIDES) cells.add(arrival.offset(ahead, up, side));
            }
        }
        return List.copyOf(cells);
    }

    private static boolean isFree(BlockPos cell, World world) {
        return world.isFree(AABB.ofSize(Vec3.atCenterOf(cell), HALF_DEPTH * 2, HALF_H * 2, HALF_W * 2));
    }

    /** The panel's corners, the middles of its edges, and its middle. */
    private static List<Vec3> points(BlockPos cell) {
        Vec3 centre = Vec3.atCenterOf(cell);
        List<Vec3> points = new ArrayList<>();
        for (int y = -1; y <= 1; y++) {
            for (int z = -1; z <= 1; z++) points.add(centre.add(0, y * HALF_H, z * HALF_W));
        }
        return List.copyOf(points);
    }
}

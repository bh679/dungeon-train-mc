package games.brennan.dungeontrain.client.menu.review;

import games.brennan.dungeontrain.editor.MenuPanelGeometry;
import games.brennan.dungeontrain.editor.review.ReviewAnchor;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.function.Predicate;

/**
 * Where exactly a review panel hangs. The server names a cell, but the build under review can have a block
 * anywhere, and a panel is wider than a cell, so it reaches into the wall beside it.
 *
 * <p>So a few spots are tried: the cell's middle, then slid sideways until the panel's edge meets the cell's,
 * then the same one block nearer the reader. The first with nothing in the panel's way is taken. In the open
 * middle of a cell there is no face to fight with for depth. When nothing is free the panel stays on the cell
 * and is {@link #covered}: drawn over the blocks, so it can always be read and pressed.</p>
 */
public record ReviewPanelPlacement(ReviewAnchor anchor, Vec3 centre, Vec3 right, Vec3 up, Vec3 normal, boolean covered) {

    /** How many blocks nearer the reader the panel may move. More would put it in their face on arrival. */
    private static final int MAX_FORWARD = 1;
    /** Kept between the panel and whatever it was slid away from. */
    private static final double CLEARANCE = 0.02;
    /** Blocks from the entrance panel to where a player arrives, and a little over. */
    private static final double ARRIVAL_REACH = 5.0;
    private static final double HALF_CELL = 0.5;
    private static final Vec3 UP = new Vec3(0, 1, 0);

    /**
     * @param halfWidth  half the panel's width in blocks, as drawn
     * @param halfHeight half its height in blocks, as drawn
     * @param free       whether nothing is drawn inside a box of the world
     */
    static ReviewPanelPlacement choose(ReviewAnchor anchor, double halfWidth, double halfHeight, Predicate<AABB> free) {
        Vec3 normal = MenuPanelGeometry.normalOf(anchor.facing());
        Vec3 right = MenuPanelGeometry.right(UP, normal);
        Vec3 cell = Vec3.atCenterOf(anchor.pos());
        double slide = Math.max(0, halfWidth - HALF_CELL) + CLEARANCE;
        for (int forward = 0; forward <= MAX_FORWARD; forward++) {
            for (double sideways : new double[] {0, slide, -slide}) {
                Vec3 centre = cell.add(normal.scale(forward)).add(right.scale(sideways));
                if (free.test(boxOf(centre, right, normal, halfWidth, halfHeight))) {
                    return new ReviewPanelPlacement(anchor, centre, right, UP, normal, false);
                }
            }
        }
        return new ReviewPanelPlacement(anchor, cell, right, UP, normal, true);
    }

    /** The panel as a thin slab. The normal is horizontal, so each corner offset is along one axis. */
    private static AABB boxOf(Vec3 centre, Vec3 right, Vec3 normal, double halfWidth, double halfHeight) {
        Vec3 half = right.scale(halfWidth).add(UP.scale(halfHeight)).add(normal.scale(CLEARANCE));
        return new AABB(centre.subtract(half), centre.add(half));
    }

    boolean isSeeBuild() {
        return anchor.spot() == ReviewAnchor.Spot.SEE_BUILD;
    }

    /**
     * Whether it is drawn over whatever stands between it and {@code eye}. The entrance panel is, from close
     * by: a player arrives in a room's doorway, one block wide, and the room's own wall would hide it.
     */
    boolean throughBlocks(Vec3 eye) {
        return covered || anchor.spot() == ReviewAnchor.Spot.ENTRANCE
            && eye.distanceToSqr(centre) <= ARRIVAL_REACH * ARRIVAL_REACH;
    }

    /** Whether {@code eye} is on the side the panel faces, and near enough to read it. */
    boolean readableFrom(Vec3 eye, double range) {
        Vec3 offset = eye.subtract(centre);
        return offset.dot(normal) > 0 && offset.lengthSqr() <= range * range;
    }
}

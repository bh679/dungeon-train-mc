package games.brennan.dungeontrain.ship.sable;

import net.minecraft.world.phys.AABB;

import java.util.List;

/**
 * Keeps the floor solid under someone who has a carriage block stuck inside them.
 *
 * <p>Lag can put a broken block back around the player. Sable's collision sweep resolves only the
 * deepest overlap per pass and throws a push away when the next cell that way is solid too. With a
 * block inside the player every pass picks that block, and the floor's own push is thrown away as
 * well (the returned block covers it), so nothing holds them and they free-fall through a solid
 * floor. Vanilla never lets a box cross a surface it started above, whatever it is stuck in; this
 * restores that for the floor only.</p>
 *
 * <p>All boxes are in the carriage's own (plot) coordinates.</p>
 */
public final class EmbeddedFloorHold {

    /** Overlap on every axis before a block counts as stuck inside: more than resting contact leaves. */
    static final double MIN_EMBED_DEPTH = 0.1;
    /** Feet this far under a floor's top still count as standing on it. */
    static final double FEET_TOLERANCE = 0.02;
    /** Sideways overlap a surface needs to count as underfoot, so a wall being brushed doesn't. */
    static final double MIN_FOOTING = 0.01;

    private EmbeddedFloorHold() {}

    /**
     * @param box     the entity's box before the move
     * @param motionY the vertical motion the sweep came back with
     * @param solids  collision boxes around the entity
     * @return the vertical motion to use: {@code motionY} itself unless the floor has to hold
     */
    public static double hold(AABB box, double motionY, List<AABB> solids) {
        if (motionY >= 0.0) return motionY;
        double endY = box.minY + motionY;
        boolean embedded = false;
        double held = motionY;
        for (AABB solid : solids) {
            embedded |= isInside(box, solid);
            double top = solid.maxY;
            if (top > endY && top <= box.minY + FEET_TOLERANCE && isUnderfoot(box, solid)) {
                held = Math.max(held, Math.min(0.0, top - box.minY));
            }
        }
        return embedded ? held : motionY;
    }

    private static boolean isInside(AABB box, AABB solid) {
        return overlapX(box, solid) > MIN_EMBED_DEPTH
                && overlapZ(box, solid) > MIN_EMBED_DEPTH
                && Math.min(box.maxY, solid.maxY) - Math.max(box.minY, solid.minY) > MIN_EMBED_DEPTH;
    }

    private static boolean isUnderfoot(AABB box, AABB solid) {
        return overlapX(box, solid) > MIN_FOOTING && overlapZ(box, solid) > MIN_FOOTING;
    }

    private static double overlapX(AABB a, AABB b) {
        return Math.min(a.maxX, b.maxX) - Math.max(a.minX, b.minX);
    }

    private static double overlapZ(AABB a, AABB b) {
        return Math.min(a.maxZ, b.maxZ) - Math.max(a.minZ, b.minZ);
    }
}

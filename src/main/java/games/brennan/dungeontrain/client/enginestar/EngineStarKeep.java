package games.brennan.dungeontrain.client.enginestar;

import net.minecraft.world.phys.Vec3;

/**
 * Whether a star or class kept by a first click shows its details bar: only while the player is within
 * {@link #KEEP_DISTANCE} of the Engine Star and facing it. Facing allows an angle between the look and the
 * cluster's centre of {@code atan(FACING_SIZE / distance)}: wide up close, narrowing with distance (63° at
 * 1 block, 45° at 2, 27° at 4). Pure.
 */
public final class EngineStarKeep {

    /** Blocks from the eye to The Engine (the cluster's centre) past which the bar hides. */
    static final double KEEP_DISTANCE = 4.0;
    /** Blocks: the facing cone's half-width at the centre; the cone's angle is atan(this / distance). */
    static final double FACING_SIZE = 2.0;
    /** Closer than this to the centre the player stands in The Engine itself: every way faces the cluster. */
    static final double AT_CENTRE = 0.1;

    private EngineStarKeep() {}

    /** True while the player at {@code eye}, looking along {@code look}, should see the kept star's bar for the cluster at {@code centre}. */
    public static boolean keeps(Vec3 eye, Vec3 look, Vec3 centre) {
        Vec3 to = centre.subtract(eye);
        double dist = to.length();
        if (dist > KEEP_DISTANCE) return false;
        if (dist < AT_CENTRE) return true;
        double cos = to.dot(look.normalize()) / dist;
        return cos >= Math.cos(maxAngle(dist));
    }

    /** Radians: the widest the look may turn from the centre at {@code dist} blocks and still face it. */
    static double maxAngle(double dist) {
        return Math.atan(FACING_SIZE / dist);
    }
}

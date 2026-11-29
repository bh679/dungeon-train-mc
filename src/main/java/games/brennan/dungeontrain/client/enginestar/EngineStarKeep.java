package games.brennan.dungeontrain.client.enginestar;

import net.minecraft.world.phys.Vec3;

/**
 * Whether a star or class kept by a first click stays kept: only while the player is within
 * {@link #KEEP_DISTANCE} of the Engine Star and still facing it. Facing means the look ray passes within
 * {@link #FACING_RADIUS} of the cluster's centre, a fixed size in the world, so the allowed angle is wide up
 * close and narrows with distance ({@code asin(FACING_RADIUS / distance)}). Inside that radius the player
 * stands in the cluster and faces it whichever way they look. Pure.
 */
public final class EngineStarKeep {

    /** Blocks from the eye to The Engine (the cluster's centre) past which the kept star lets go. */
    static final double KEEP_DISTANCE = 4.0;
    /** Blocks: the cluster's radius ({@link EngineStarScene#RADIUS}) plus a little slack. */
    static final double FACING_RADIUS = EngineStarScene.RADIUS + 0.5;

    private EngineStarKeep() {}

    /** True while the player at {@code eye}, looking along {@code look}, keeps a star of the cluster at {@code centre}. */
    public static boolean keeps(Vec3 eye, Vec3 look, Vec3 centre) {
        Vec3 to = centre.subtract(eye);
        double dist = to.length();
        if (dist > KEEP_DISTANCE) return false;
        if (dist <= FACING_RADIUS) return true;
        Vec3 dir = look.normalize();
        double along = to.dot(dir);
        if (along <= 0) return false;
        return to.subtract(dir.scale(along)).length() <= FACING_RADIUS;
    }
}

package games.brennan.dungeontrain.client.menu;

import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * Where a camera ray meets a world-space panel's plane, in the panel's own coordinates. Shared by
 * every panel raycast; reach limits, closest-panel picking and hover state stay with the caller.
 */
public final class PanelRay {

    /** Rays closer to parallel with the panel than this never hit it. */
    private static final double PARALLEL_EPSILON = 1.0e-6;

    /**
     * A hit on the panel plane.
     *
     * @param x panel-local distance along the panel's right axis, before the world-space scale
     * @param y panel-local distance along the panel's up axis, before the world-space scale
     * @param t distance along the ray, in blocks
     */
    public record Hit(double x, double y, double t) {}

    /**
     * @param anchor the panel's origin in the world
     * @param worldScale the uniform scale the renderer draws the panel at; the hit is divided by
     *     it so layout rectangles written for scale 1 still apply
     * @return the hit, or {@code null} when the ray runs parallel to the panel or the panel is
     *     behind the camera
     */
    @Nullable
    public static Hit hit(Vec3 anchor, Vec3 right, Vec3 up, Vec3 normal,
                          Vec3 rayOrigin, Vec3 rayDir, double worldScale) {
        Vec3 offset = rayOrigin.subtract(anchor);
        double dz = rayDir.dot(normal);
        if (Math.abs(dz) < PARALLEL_EPSILON) return null;
        double t = -offset.dot(normal) / dz;
        if (t < 0) return null;
        double hitX = offset.dot(right) + t * rayDir.dot(right);
        double hitY = offset.dot(up) + t * rayDir.dot(up);
        if (worldScale != 1.0) {
            hitX /= worldScale;
            hitY /= worldScale;
        }
        return new Hit(hitX, hitY, t);
    }

    private PanelRay() {}
}

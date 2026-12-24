package games.brennan.dungeontrain.worldgen;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The player's own frame while gravity rolls ({@link GravityRoll}): the world turned by the roll angle about
 * the track (X axis), so the player's "down" is gravity's direction. The player keeps a <em>local</em> yaw and
 * pitch in this frame — mouse look, walking and the camera all work in it — and the world-space look the game
 * uses for aiming, clicking and the server is that local look turned into the world.
 *
 * <p>Pure maths (JOML only), so it unit-tests without Minecraft. Yaw and pitch use Minecraft's convention:
 * yaw 0 faces +Z, -90 faces +X; pitch is positive looking down.</p>
 */
public final class GravityFrame {

    /** A surface counts as ground while its normal is within this many degrees of "up". */
    public static final double WALKABLE_DEGREES = 70.0;
    private static final double WALKABLE_COS = Math.cos(Math.toRadians(WALKABLE_DEGREES));
    private static final double D2R = Math.PI / 180.0;

    private GravityFrame() {}

    /** {@code v} turned from the player's frame into the world: rotation by {@code theta} about +X. */
    public static double[] toWorld(double theta, double x, double y, double z) {
        double c = Math.cos(theta), s = Math.sin(theta);
        return new double[] {x, y * c - z * s, y * s + z * c};
    }

    /** {@code v} turned from the world into the player's frame (the inverse of {@link #toWorld}). */
    public static double[] toLocal(double theta, double x, double y, double z) {
        return toWorld(-theta, x, y, z);
    }

    /** Unit look vector for a yaw and pitch (degrees), as Minecraft computes it. */
    public static double[] look(double yawDeg, double pitchDeg) {
        double y = yawDeg * D2R, p = pitchDeg * D2R;
        return new double[] {-Math.sin(y) * Math.cos(p), -Math.sin(p), Math.cos(y) * Math.cos(p)};
    }

    /** {yaw, pitch} in degrees of a look vector. */
    public static double[] yawPitch(double[] v) {
        double h = Math.sqrt(v[0] * v[0] + v[2] * v[2]);
        double yaw = Math.toDegrees(Math.atan2(-v[0], v[2]));
        double pitch = Math.toDegrees(Math.atan2(-v[1], h));
        return new double[] {yaw, pitch};
    }

    /** World {yaw, pitch} of the local look {@code (yawL, pitchL)} at roll {@code theta}. */
    public static double[] worldLook(double theta, double yawL, double pitchL) {
        double[] l = look(yawL, pitchL);
        return yawPitch(toWorld(theta, l[0], l[1], l[2]));
    }

    /** Local {yaw, pitch} of the world look {@code (yaw, pitch)} at roll {@code theta}. */
    public static double[] localLook(double theta, double yaw, double pitch) {
        double[] l = look(yaw, pitch);
        return yawPitch(toLocal(theta, l[0], l[1], l[2]));
    }

    /**
     * Camera {yaw, pitch, roll} in degrees, as {@code Camera.setRotation} takes them, for the local look
     * {@code (yawL, pitchL)} at roll {@code theta}: the normal camera for that look, with the whole frame turned
     * by the roll. {@code Camera.setRotation} builds {@code rotationYXZ(π − yaw, −pitch, −roll)}.
     */
    public static double[] cameraAngles(double theta, double yawL, double pitchL) {
        Quaternionf q = new Quaternionf().rotationX((float) theta)
                .mul(new Quaternionf().rotationYXZ((float) (Math.PI - yawL * D2R), (float) (-pitchL * D2R), 0f));
        Vector3f e = q.getEulerAnglesYXZ(new Vector3f());
        return new double[] {(Math.PI - e.y) / D2R, -e.x / D2R, -e.z / D2R};
    }

    /** True when a face with outward normal {@code (nx, ny, nz)} is walkable for gravity {@code dir}. */
    public static boolean walkable(double nx, double ny, double nz, double[] dir) {
        return -(nx * dir[0] + ny * dir[1] + nz * dir[2]) > WALKABLE_COS;
    }

    /**
     * Velocity after one tick of friction and gravity: the part along "up" ({@code -dir}) loses gravity
     * {@code g} then keeps {@code 0.98} of itself (vanilla's vertical drag), the rest keeps {@code friction} of
     * itself (vanilla's horizontal drag, ground or air) — vanilla's {@code travel} turned to the gravity frame.
     */
    public static double[] dragAndFall(double vx, double vy, double vz, double[] dir, double g, double friction) {
        double ux = -dir[0], uy = -dir[1], uz = -dir[2];
        double along = vx * ux + vy * uy + vz * uz;
        double px = vx - along * ux, py = vy - along * uy, pz = vz - along * uz;
        double a = (along - g) * 0.98;
        return new double[] {px * friction + a * ux, py * friction + a * uy, pz * friction + a * uz};
    }

    /**
     * Velocity after one tick standing on walkable surfaces whose normals lie along Y ({@code onY}) and/or Z
     * ({@code onZ}). Gravity only presses into those surfaces — its part along them is dropped, so a player
     * stands still on any walkable surface instead of sliding down it like a slope — and only motion into them
     * is dragged like falling ({@code 0.98}); motion along them gets ground {@code friction}.
     */
    public static double[] stand(double vx, double vy, double vz, double[] dir, double g, double friction,
                                 boolean onY, boolean onZ) {
        double nx = vx * friction;
        double ny = onY ? vy * 0.98 + g * dir[1] : vy * friction;
        double nz = onZ ? vz * 0.98 + g * dir[2] : vz * friction;
        return new double[] {nx, ny, nz};
    }

    /** True when input {@code in} along a surface's axis walks away from that surface (which lies on {@code side}). */
    public static boolean leaves(double in, double side) {
        return in * side < -1e-9;
    }

    /**
     * Walking input moved onto the surfaces stood on, at full speed. {@code onY}/{@code onZ} say which surfaces
     * are stood on (floor or ceiling, a wall) and {@code ySide}/{@code zSide} which way each lies (−1 / +1).
     *
     * <ul>
     *   <li><b>Walking into a surface stood on</b> (in a corner, toward the wall): that surface is the one walked
     *       along — its part of the input goes, the rest stays, even where that lifts off the other surface. So
     *       walking at a wall in a floor-and-wall corner walks up the wall, the way the player faces.</li>
     *   <li><b>Otherwise</b>: the parts that would lift off a surface stood on go, so keys walk along the floor
     *       or wall rather than up off it.</li>
     * </ul>
     * Unchanged when that leaves nothing (walking straight at a single surface).
     */
    public static double[] alongSurface(double x, double y, double z, boolean onY, double ySide, boolean onZ, double zSide) {
        double len = Math.sqrt(x * x + y * y + z * z);
        if (len < 1e-9) return new double[] {x, y, z};
        double intoY = onY ? y * ySide : 0.0, intoZ = onZ ? z * zSide : 0.0;
        double ny = y, nz = z;
        if (intoY > 1e-9 || intoZ > 1e-9) {
            if (intoY >= intoZ) ny = 0.0;
            else nz = 0.0;
        } else {
            if (onY && intoY < 0.0) ny = 0.0;
            if (onZ && intoZ < 0.0) nz = 0.0;
        }
        double l2 = Math.sqrt(x * x + ny * ny + nz * nz);
        if (l2 < 1e-9) return new double[] {x, y, z};
        double k = len / l2;
        return new double[] {x * k, ny * k, nz * k};
    }
}

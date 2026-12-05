package games.brennan.dungeontrain.client.constellation;

import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Where the constellation patch hangs: a flat disc facing the camera's origin, over the horizon the
 * player faced when they last started a cosmic apple (south until then), as high as they were looking
 * ({@link #elevationFor}: smoothly 15 to 45 degrees up), {@link #DISTANCE} blocks out (sky distance, the same as the sky dome). Camera-
 * relative and orientation-only, so the patch stays put in the sky as the player walks and the train
 * moves, the way the moon does. Its size follows the player's FOV setting and GUI scale
 * ({@link #angularRadiusFor}), so the perks menu drawn on it measures the same on screen as the 2D menu.
 * Pure maths, unit-tested.
 */
public final class ConstellationGeometry {

    public static final float DISTANCE = 100.0f;
    /** The highest the disc's centre hangs, and where it hangs until an apple says otherwise. */
    public static final float ELEVATION_DEG = 45.0f;
    /** Where it hangs when the player looked below the horizon. */
    public static final float LOW_ELEVATION_DEG = 30.0f;
    /** Where it hangs when the player looked level at the horizon. */
    public static final float HORIZON_ELEVATION_DEG = 35.0f;
    /** How far up the player looks (degrees) for the highest, {@link #ELEVATION_DEG}. */
    public static final float TOP_LOOK_DEG = 15.0f;
    /** How far down the player looks (degrees) for {@link #LOW_ELEVATION_DEG}. */
    public static final float BOTTOM_LOOK_DEG = 15.0f;
    /** Where it hangs when the player looked far down, {@link #FLOOR_LOOK_DEG} or more: the lowest. */
    public static final float FLOOR_ELEVATION_DEG = 15.0f;
    /** How far down the player looks (degrees) for the lowest, {@link #FLOOR_ELEVATION_DEG}. */
    public static final float FLOOR_LOOK_DEG = 45.0f;
    /** Half the angle the disc spans across, from its centre, until the first {@link #fit}. */
    public static final float DEFAULT_ANGULAR_RADIUS_DEG = 30.0f;
    /** The narrowest and widest {@link #fit} allows, degrees: well past what FOV 30 to 110 asks for. */
    static final float MIN_ANGULAR_RADIUS_DEG = 5.0f, MAX_ANGULAR_RADIUS_DEG = 75.0f;

    /** The disc's frame: toward its centre, its right (as seen facing it), its up, and its radius in blocks. */
    private record Axes(Vector3f forward, Vector3f right, Vector3f up, float radius) {}

    /** South until an apple says otherwise ({@link #setHeading}). */
    private static volatile Axes axes = axesFor(0f, ELEVATION_DEG, radiusFor(DEFAULT_ANGULAR_RADIUS_DEG));

    /** The disc's radius in blocks at {@link #DISTANCE} for a half-angle of {@code angularRadiusDeg}. */
    static float radiusFor(float angularRadiusDeg) {
        float deg = Math.max(MIN_ANGULAR_RADIUS_DEG, Math.min(MAX_ANGULAR_RADIUS_DEG, angularRadiusDeg));
        return (float) (DISTANCE * Math.tan(Math.toRadians(deg)));
    }

    /**
     * The disc's half-angle (degrees) that shows the perks menu at the 2D menu's size: one GUI pixel of
     * the sky picture takes the screen space one GUI pixel takes. {@code skyRadiusGui} is the disc's
     * radius on the picture in GUI pixels ({@code SkyViewAccess.skySquare}), {@code guiHeight} the
     * window's height in GUI pixels and {@code fovDeg} the vertical FOV, looking straight at the disc.
     */
    public static float angularRadiusFor(float skyRadiusGui, float guiHeight, float fovDeg) {
        if (guiHeight <= 0f || skyRadiusGui <= 0f) return DEFAULT_ANGULAR_RADIUS_DEG;
        double tan = skyRadiusGui / (guiHeight / 2.0) * Math.tan(Math.toRadians(fovDeg / 2.0));
        return (float) Math.toDegrees(Math.atan(tan));
    }

    /** Size the disc to span {@code angularRadiusDeg} from its centre, where it hangs now. */
    public static void fit(float angularRadiusDeg) {
        Axes a = axes;
        float radius = radiusFor(angularRadiusDeg);
        if (Math.abs(radius - a.radius()) < 1.0e-4f) return;
        axes = new Axes(a.forward(), a.right(), a.up(), radius);
    }

    /** The disc's radius in blocks at {@link #DISTANCE}, now. */
    public static float radius() {
        return axes.radius();
    }

    /**
     * Turn the disc to hang over the horizon {@code yawDegrees} faces (Minecraft yaw: 0 is south, 90
     * west), {@link #ELEVATION_DEG} up. Back to the start (leaving a world, tests).
     */
    public static void setHeading(float yawDegrees) {
        aim(yawDegrees, ELEVATION_DEG);
    }

    /**
     * Hang the disc where the player looks as they start a cosmic apple: over the horizon {@code yawDegrees}
     * faces, as high as {@link #elevationFor} their {@code pitchDegrees} (Minecraft pitch: negative is up).
     */
    public static void aimAt(float yawDegrees, float pitchDegrees) {
        aim(yawDegrees, elevationFor(-pitchDegrees));
    }

    private static void aim(float yawDegrees, float elevationDegrees) {
        heading = yawDegrees;
        elevation = elevationDegrees;
        axes = axesFor(yawDegrees, elevationDegrees, axes.radius());
    }

    /**
     * How high the disc's centre hangs (degrees above the horizon) for a player looking {@code lookUpDeg}
     * above it, smoothly: {@link #FLOOR_ELEVATION_DEG} at {@link #FLOOR_LOOK_DEG} down or lower,
     * {@link #LOW_ELEVATION_DEG} at {@link #BOTTOM_LOOK_DEG} down, {@link #HORIZON_ELEVATION_DEG} looking
     * level, {@link #ELEVATION_DEG} at {@link #TOP_LOOK_DEG} up or higher, and evenly in between.
     */
    static float elevationFor(float lookUpDeg) {
        if (lookUpDeg < -BOTTOM_LOOK_DEG) {
            float t = Math.min(1f, (-lookUpDeg - BOTTOM_LOOK_DEG) / (FLOOR_LOOK_DEG - BOTTOM_LOOK_DEG));
            return LOW_ELEVATION_DEG + (FLOOR_ELEVATION_DEG - LOW_ELEVATION_DEG) * t;
        }
        if (lookUpDeg < 0f) {
            float t = Math.min(1f, -lookUpDeg / BOTTOM_LOOK_DEG);
            return HORIZON_ELEVATION_DEG + (LOW_ELEVATION_DEG - HORIZON_ELEVATION_DEG) * t;
        }
        float t = Math.min(1f, lookUpDeg / TOP_LOOK_DEG);
        return HORIZON_ELEVATION_DEG + (ELEVATION_DEG - HORIZON_ELEVATION_DEG) * t;
    }

    /** The yaw the disc hangs over now, and how high. */
    private static volatile float heading;
    private static volatile float elevation = ELEVATION_DEG;

    /** How far round (degrees) a new heading must be before the disc counts as turned. */
    static final float TURN_DEG = 1.0f;

    /** Would {@link #aimAt} this yaw and pitch move the disc from where it is? */
    public static boolean movesFrom(float yawDegrees, float pitchDegrees) {
        return turns(heading, yawDegrees) || Math.abs(elevationFor(-pitchDegrees) - elevation) > TURN_DEG;
    }

    static boolean turns(float fromYaw, float toYaw) {
        float d = Math.abs(((toYaw - fromYaw) % 360f + 540f) % 360f - 180f);
        return d > TURN_DEG;
    }

    static Axes axesFor(float yawDegrees, float elevationDegrees, float radius) {
        double yaw = Math.toRadians(yawDegrees), e = Math.toRadians(elevationDegrees);
        float hx = (float) -Math.sin(yaw), hz = (float) Math.cos(yaw);
        Vector3f forward = new Vector3f(hx * (float) Math.cos(e), (float) Math.sin(e), hz * (float) Math.cos(e));
        // facing the disc, its right is the player's right: facing south, west (-X)
        Vector3f right = new Vector3f(-hz, 0f, hx);
        Vector3f up = new Vector3f(right).cross(forward);
        return new Axes(forward, right, up, radius);
    }

    public static Vector3f forward() {
        return new Vector3f(axes.forward());
    }

    public static Vector3f right() {
        return new Vector3f(axes.right());
    }

    public static Vector3f up() {
        return new Vector3f(axes.up());
    }

    private ConstellationGeometry() {}

    /** A point on the disc's plane, from its centre-relative coordinates in radii ({@code -1..1}). */
    public static Vector3f point(float x, float y) {
        Axes a = axes;
        return new Vector3f(a.forward()).mul(DISTANCE)
            .add(new Vector3f(a.right()).mul(x * a.radius()))
            .add(new Vector3f(a.up()).mul(y * a.radius()));
    }

    /** {@link #point(float, float)} into {@code dest}, with no new vectors. Returns {@code dest}. */
    public static Vector3f point(float x, float y, Vector3f dest) {
        Axes a = axes;
        Vector3f f = a.forward(), r = a.right(), u = a.up();
        float sx = x * a.radius(), sy = y * a.radius();
        return dest.set(f.x * DISTANCE + r.x * sx + u.x * sy, f.y * DISTANCE + r.y * sx + u.y * sy,
            f.z * DISTANCE + r.z * sx + u.z * sy);
    }

    /**
     * The disc's plane as a matrix into {@code dest}: {@code (x, y, 0)} in radii goes to
     * {@link #point(float, float)}. A mesh built on the plane once can be drawn wherever the disc is aimed.
     * Returns {@code dest}.
     */
    public static Matrix4f patchMatrix(Matrix4f dest) {
        Axes a = axes;
        Vector3f f = a.forward(), r = a.right(), u = a.up();
        float s = a.radius();
        return dest.set(
            r.x * s, r.y * s, r.z * s, 0f,
            u.x * s, u.y * s, u.z * s, 0f,
            f.x, f.y, f.z, 0f,
            f.x * DISTANCE, f.y * DISTANCE, f.z * DISTANCE, 1f);
    }

    /**
     * Where a view ray from the camera meets the disc, in radii from its centre ({@code x} right,
     * {@code y} up), or null when the ray points away from the disc's plane.
     */
    public static float[] hit(Vector3f look) {
        Axes a = axes;
        float facing = look.dot(a.forward());
        if (facing <= 1.0e-4f) return null;
        float t = DISTANCE / facing;
        Vector3f p = new Vector3f(look).mul(t).sub(new Vector3f(a.forward()).mul(DISTANCE));
        return new float[] {p.dot(a.right()) / a.radius(), p.dot(a.up()) / a.radius()};
    }
}

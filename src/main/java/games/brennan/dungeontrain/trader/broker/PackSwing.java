package games.brennan.dungeontrain.trader.broker;

/**
 * Where a Riding Trader's Edible Backpack sits as it swings from their back (swing 0) round their right
 * side to the front (swing 1), as Brennan approved in {@code docs/design/broker/18-edible-backpack-swing.png}.
 * Positions are in villager model pixels, origin at the body pivot, {@code +z} behind the trader.
 * Pure, so it is tested without a client.
 */
public final class PackSwing {

    /** Swing progress per tick: half a second from back to front. */
    public static final float STEP = 0.1f;

    private static final float BACK_Y = 6.5f;
    private static final float FRONT_Y = 13.0f;
    private static final float BASE_RADIUS = 4.5f;
    private static final float SIDE_BULGE = 1.6f;
    private static final float FRONT_SCALE = 0.8f;

    /** One frame of the pack: centre position, yaw in radians (0 = on the back) and scale. */
    public record Pose(float x, float y, float z, float yaw, float scale) {}

    private PackSwing() {}

    /** Eased progress: slow out of each end, fastest at the side. */
    public static float ease(float t) {
        float c = clamp(t);
        return 0.5f - 0.5f * (float) Math.cos(Math.PI * c);
    }

    /** The pack's pose at raw swing progress {@code t} (0 = back, 1 = front). */
    public static Pose pose(float t) {
        float e = ease(t);
        float theta = (float) Math.PI * e;
        float r = BASE_RADIUS + SIDE_BULGE * (float) Math.sin(theta);
        return new Pose(
            -r * (float) Math.sin(theta),
            BACK_Y + (FRONT_Y - BACK_Y) * e,
            r * (float) Math.cos(theta),
            theta,
            1.0f - (1.0f - FRONT_SCALE) * e);
    }

    /** One tick of the swing towards the front ({@code open}) or the back. */
    public static float step(float current, boolean open) {
        return open ? Math.min(1.0f, current + STEP) : Math.max(0.0f, current - STEP);
    }

    private static float clamp(float t) {
        return Math.max(0.0f, Math.min(1.0f, t));
    }
}

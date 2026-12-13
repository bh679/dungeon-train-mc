package games.brennan.dungeontrain.archivebot;

import net.minecraft.util.Mth;

/** Pure check for "is the bot facing that spot yet", so the archive opens only once it has turned to you. */
final class ArchiveBotFacing {

    /** How close, in degrees, the body must be to facing the player before the archive opens. */
    static final float OPEN_TOLERANCE_DEGREES = 15f;

    private ArchiveBotFacing() {}

    /** The body yaw that faces a point {@code dx}, {@code dz} away (Minecraft's yaw: 0 = south). */
    static float yawTo(double dx, double dz) {
        return (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90f;
    }

    /** True when {@code bodyYaw} is within {@code tolerance} degrees of facing {@code dx}, {@code dz}. */
    static boolean facing(float bodyYaw, double dx, double dz, float tolerance) {
        if (dx * dx + dz * dz < 1.0E-4) return true;
        return Math.abs(Mth.wrapDegrees(yawTo(dx, dz) - bodyYaw)) <= tolerance;
    }
}

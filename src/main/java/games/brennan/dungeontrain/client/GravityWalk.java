package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.worldgen.GravityBody;
import games.brennan.dungeontrain.worldgen.GravityFrame;
import games.brennan.dungeontrain.worldgen.GravityRoll;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;

/**
 * Walking, looking and standing in the gravity frame ({@link GravityFrame}) while gravity rolls. Client only:
 * player movement is client-authoritative.
 *
 * <ul>
 *   <li><b>Look</b>: the mouse turns a local yaw/pitch; the player's real (world) rotation is that look turned
 *       into the world, so aiming and clicking follow the crosshair.</li>
 *   <li><b>Walk</b>: replaces vanilla's on-foot move (not swimming). Keys move in the plane across gravity,
 *       friction and drag work in that frame, and gravity pulls along the roll. The rest of vanilla's
 *       {@code travel} still runs, so Sable carries the player with the train.</li>
 *   <li><b>Stand</b>: any surface the last move was stopped by counts as ground when its normal is within
 *       {@link GravityFrame#WALKABLE_DEGREES} of "up" — floor, wall or ceiling, two at once in a corner. Standing
 *       gives ground friction, ground speed and lets vanilla's jump fire (turned by {@code GravityRollClient}).</li>
 * </ul>
 */
public final class GravityWalk {

    /** Friction of a wall or ceiling surface (a normal block's slipperiness). */
    private static final float SURFACE_FRICTION = 0.6f;
    private static final double EPS = 1e-6;

    private static boolean active;
    private static double localYaw, localPitch;
    /** The world rotation last set from the local look, to tell when something else turned the player. */
    private static float setYaw, setPitch;
    private static boolean grounded, floorContact;
    /** The side the hitbox lay along last tick ({@link GravityBody#axis}). */
    private static int lastAxis;
    private static boolean walkedThisTick;

    private GravityWalk() {}

    /** True while the player's look and walk are in the gravity frame. */
    public static boolean isActive() {
        return active;
    }

    /** True once since the last call if {@link #travel} moved the player this tick (so no extra pull is due). */
    public static boolean consumeWalked() {
        boolean w = walkedThisTick;
        walkedThisTick = false;
        return w;
    }

    public static double localYaw() {
        return localYaw;
    }

    public static double localPitch() {
        return localPitch;
    }

    /** Start, keep or stop the gravity frame for this tick, and keep the world rotation in step with the roll. */
    public static void update(LocalPlayer player, boolean applies) {
        int axis = GravityBody.axis(GravityBody.theta(player));
        if (axis != lastAxis) {
            recenter(player, lastAxis, axis);
            lastAxis = axis;
        }
        double theta = applies ? GravityRoll.angleAt(player.getX()) : 0.0;
        if (theta == 0.0) {
            active = false;
            grounded = false;
            return;
        }
        if (!active || externallyTurned(player)) {
            double[] l = GravityFrame.localLook(theta, player.getYRot(), player.getXRot());
            localYaw = l[0];
            localPitch = l[1];
            active = true;
        }
        applyWorldLook(player, theta);
    }

    /** Mouse look: turn the local look and the world rotation with it. Returns false to leave it to vanilla. */
    public static boolean turn(LocalPlayer player, double dYaw, double dPitch) {
        if (!active) return false;
        localYaw += dYaw * 0.15;
        localPitch = Mth.clamp(localPitch + dPitch * 0.15, -90.0, 90.0);
        applyWorldLook(player, GravityRoll.angleAt(player.getX()));
        return true;
    }

    /**
     * The hitbox just turned to another side ({@link GravityBody}): move the player so the box keeps its
     * centre, or, if that is blocked, the nearest free spot along the new "up" within half a body length.
     */
    private static void recenter(LocalPlayer player, int from, int to) {
        double w = player.getBbWidth(), h = player.getBbHeight();
        Vec3 c = GravityBody.center(player.position(), h, from);
        Vec3 feet = GravityBody.feetFor(c, h, to);
        Vec3 up = GravityBody.upAxis(to);
        Vec3 chosen = feet;
        search:
        for (double k = 0.0; k <= h / 2.0 + 1e-9; k += 0.1) {
            for (double sgn : new double[] {1.0, -1.0}) {
                Vec3 f = feet.add(up.scale(k * sgn));
                if (player.level().noCollision(player, GravityBody.box(f, w, h, to))) {
                    chosen = f;
                    break search;
                }
            }
        }
        Vec3 d = chosen.subtract(player.position());
        player.setPos(chosen);
        player.xo += d.x;
        player.yo += d.y;
        player.zo += d.z;
        player.xOld += d.x;
        player.yOld += d.y;
        player.zOld += d.z;
    }

    private static boolean externallyTurned(LocalPlayer player) {
        return Math.abs(Mth.wrapDegrees(player.getYRot() - setYaw)) > 0.5f || Math.abs(player.getXRot() - setPitch) > 0.5f;
    }

    private static void applyWorldLook(LocalPlayer player, double theta) {
        double[] w = GravityFrame.worldLook(theta, localYaw, localPitch);
        float yaw = player.getYRot() + Mth.wrapDegrees((float) w[0] - player.getYRot());
        float pitch = Mth.clamp((float) w[1], -90f, 90f);
        player.yRotO += yaw - player.getYRot();
        player.xRotO += pitch - player.getXRot();
        player.setYRot(yaw);
        player.setXRot(pitch);
        setYaw = yaw;
        setPitch = pitch;
    }

    /** Velocity and ground state to set once vanilla's {@code travel} has finished ({@link #finishTravel}). */
    private static Vec3 pendingVelocity;

    /**
     * Vanilla's on-foot move, in the gravity frame: replaces {@code handleRelativeFrictionAndCalculateMovement}
     * (keys, then {@code move}) and works out the drag and gravity that {@link #finishTravel} applies once
     * vanilla's {@code travel} has run to its end. Only the move is replaced, not all of {@code travel}, so
     * Sable's hook at the end of {@code travel} still carries the player with the train they stand in or on.
     * Returns null (vanilla moves) when the frame is off or the player is swimming, in lava, gliding, flying,
     * on a ladder or riding something.
     */
    public static Vec3 move(LocalPlayer player, Vec3 input) {
        pendingVelocity = null;
        if (!active) return null;
        if (player.isInWater() || player.isInLava() || player.isFallFlying() || player.getAbilities().flying
                || player.onClimbable() || player.isPassenger()) return null;
        double theta = GravityRoll.angleAt(player.getX());
        if (theta == 0.0) return null;
        double[] dir = GravityRoll.direction(theta);

        float slip = floorContact
                ? player.level().getBlockState(player.getBlockPosBelowThatAffectsMyMovement()).getFriction(player.level(), player.getBlockPosBelowThatAffectsMyMovement(), player)
                : SURFACE_FRICTION;
        float speed = grounded ? player.getSpeed() * (0.21600002f / (slip * slip * slip)) : 0.02f;
        double[] in = GravityFrame.toWorld(theta, inputX(input, speed, localYaw), 0.0, inputZ(input, speed, localYaw));

        Vec3 v = player.getDeltaMovement().add(in[0], in[1], in[2]);
        player.setDeltaMovement(v);
        Vec3 before = player.position();
        player.move(MoverType.SELF, v);
        Vec3 moved = player.position().subtract(before);
        contacts(v, moved, dir);

        Vec3 after = player.getDeltaMovement();
        double friction = grounded ? slip * 0.91 : 0.91;
        double[] d = GravityFrame.dragAndFall(after.x, after.y, after.z, dir, player.getGravity(), friction);
        pendingVelocity = new Vec3(d[0], d[1], d[2]);
        walkedThisTick = true;
        return after;
    }

    /** End of vanilla's {@code travel}: replace its world-down drag and gravity with the gravity frame's. */
    public static void finishTravel(LocalPlayer player) {
        if (pendingVelocity == null) return;
        player.setDeltaMovement(pendingVelocity);
        player.setOnGround(grounded);
        if (grounded) player.resetFallDistance();
        pendingVelocity = null;
    }

    /** Which sides stopped the move; ground is any of them walkable for this gravity. */
    private static void contacts(Vec3 wanted, Vec3 moved, double[] dir) {
        grounded = false;
        floorContact = false;
        double[][] axes = {{wanted.x, moved.x, 1, 0, 0}, {wanted.y, moved.y, 0, 1, 0}, {wanted.z, moved.z, 0, 0, 1}};
        for (double[] a : axes) {
            if (Math.abs(a[0]) < EPS || Math.abs(a[1]) >= Math.abs(a[0]) - EPS) continue;
            double s = -Math.signum(a[0]);   // the face's normal points back against the move
            if (GravityFrame.walkable(s * a[2], s * a[3], s * a[4], dir)) {
                grounded = true;
                if (a[3] > 0 && s > 0) floorContact = true;
            }
        }
    }

    /** Vanilla's {@code getInputVector}, X part: the input turned by the local yaw. */
    private static double inputX(Vec3 input, float speed, double yaw) {
        Vec3 v = scaled(input, speed);
        double r = yaw * Math.PI / 180.0;
        return v.x * Math.cos(r) - v.z * Math.sin(r);
    }

    private static double inputZ(Vec3 input, float speed, double yaw) {
        Vec3 v = scaled(input, speed);
        double r = yaw * Math.PI / 180.0;
        return v.z * Math.cos(r) + v.x * Math.sin(r);
    }

    private static Vec3 scaled(Vec3 input, float speed) {
        double l = input.lengthSqr();
        if (l < 1.0E-7) return Vec3.ZERO;
        return (l > 1.0 ? input.normalize() : input).scale(speed);
    }

    /** Forget everything (logout). */
    public static void reset() {
        active = false;
        grounded = false;
        floorContact = false;
        walkedThisTick = false;
        pendingVelocity = null;
        lastAxis = 0;
    }
}

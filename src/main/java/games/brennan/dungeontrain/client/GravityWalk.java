package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.worldgen.GravityBody;
import games.brennan.dungeontrain.worldgen.GravityFrame;
import games.brennan.dungeontrain.worldgen.GravityRoll;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.AABB;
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
 *       gives ground friction and speed, walks along the surface, never slides down it
 *       ({@link GravityFrame#stand}) and lets vanilla's jump fire (turned by {@code GravityRollClient}).</li>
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
    /** Walkable surfaces stood on last tick, by their normal's axis (floor/ceiling: Y; walls: Z). */
    private static boolean onY, onZ;
    /** Which way each stood-on surface lies from the player (−1 below / to −Z, +1 above / to +Z). */
    private static double ySide, zSide;
    /** The roll the local player's body follows ({@link #advanceBody}). */
    private static double bodyTheta;
    private static boolean bodyStarted;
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
        double bodyBefore = easedBodyTheta(GravityBody.theta(player));
        advanceBody(GravityBody.theta(player));
        bodyStarted = true;
        restOnGravitySide(player, bodyBefore, bodyTheta);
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

    /** Most the body turns per tick toward a sudden change of roll (radians): about a second for 60°. */
    private static final double BODY_TURN_PER_TICK = Math.toRadians(3.0);

    /**
     * Advance the local player's body roll one tick toward the roll gravity has now, by the shortest way and at
     * most {@link #BODY_TURN_PER_TICK}. Following the roll as the train rides it moves far less than that a tick,
     * so it is matched exactly; only a sudden change (flying, gliding, riding, a dimensional room's doorway) is
     * eased, so the hitbox never lands inside the floor or wall it was against.
     */
    private static void advanceBody(double raw) {
        double d = Math.IEEEremainder(raw - bodyTheta, 2.0 * Math.PI);
        if (Math.abs(d) <= BODY_TURN_PER_TICK) bodyTheta = raw;
        else bodyTheta += Math.signum(d) * BODY_TURN_PER_TICK;
    }

    /** The local player's body roll for {@code GravityBody#bodyTheta} (the raw roll before the first tick). */
    public static double easedBodyTheta(double raw) {
        return bodyStarted ? bodyTheta : raw;
    }

    /**
     * The body turned from {@code from} to {@code to} (the roll moved on, or the body is easing after a sudden
     * change), so the hitbox changed size ({@link GravityBody#box}). Move the player so the box keeps the faces
     * gravity presses it against and grows or shrinks only away from them: a box that grew into the wall it rests
     * on would be inside it, where the game no longer stops it and the server keeps putting it back. A box sized
     * by the roll alone (vanilla's bottom anchor) does exactly that the moment gravity leans toward a wall.
     */
    private static void restOnGravitySide(LocalPlayer player, double from, double to) {
        if (from == to) return;
        double w = player.getBbWidth(), h = player.getBbHeight();
        Vec3 pos = player.position();
        AABB a = GravityBody.box(pos, w, h, from);
        AABB b = GravityBody.box(pos, w, h, to);
        double[] g = GravityRoll.direction(to);
        double dy = g[1] > 1e-6 ? a.maxY - b.maxY : 0.0;               // bottom stays put already
        double dz = g[2] < -1e-6 ? a.minZ - b.minZ : g[2] > 1e-6 ? a.maxZ - b.maxZ : 0.0;
        if (Math.abs(dy) < 1e-12 && Math.abs(dz) < 1e-12) return;
        player.setPos(pos.x, pos.y + dy, pos.z + dz);
        player.yo += dy;
        player.zo += dz;
        player.yOld += dy;
        player.zOld += dz;
    }

    /**
     * The move just made changed the player's X, and with it the roll and the size of their hitbox. Re-rest the
     * hitbox on its surfaces now, before the position goes to the server: the server sizes the hitbox by the new
     * X, so a position still rested for the old X put its hitbox a hair inside the wall or ceiling the player
     * walked along, and the server sent them back every step. (On the train this never showed: train blocks are
     * not world blocks.) Left to {@link #update} while the body is easing after a sudden change.
     */
    private static void followRoll(LocalPlayer player) {
        double raw = GravityBody.theta(player);
        if (raw == bodyTheta || Math.abs(Math.IEEEremainder(raw - bodyTheta, 2.0 * Math.PI)) > BODY_TURN_PER_TICK) return;
        double from = bodyTheta;
        bodyTheta = raw;
        restOnGravitySide(player, from, raw);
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
        if (grounded) in = GravityFrame.alongSurface(in[0], in[1], in[2], onY, ySide, onZ, zSide);

        Vec3 v = player.getDeltaMovement().add(in[0], in[1], in[2]);
        leftY = false;
        leftZ = false;
        if (grounded && onY && onZ) v = leaveCorner(v, in);
        v = guardSneak(player, v);
        player.setDeltaMovement(v);
        Vec3 before = player.position();
        movingInFrame = true;
        try {
            player.move(MoverType.SELF, v);
        } finally {
            movingInFrame = false;
        }
        holdAfterMove(player, before);
        Vec3 moved = player.position().subtract(before);
        contacts(v, moved, dir);
        followRoll(player);

        Vec3 after = player.getDeltaMovement();
        double[] d = grounded
                ? GravityFrame.stand(after.x, after.y, after.z, dir, player.getGravity(), slip * 0.91, onY, onZ)
                : GravityFrame.dragAndFall(after.x, after.y, after.z, dir, player.getGravity(), 0.91);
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

    /**
     * In a corner gravity presses the player into both surfaces every tick, harder than a slow (sneaking) step
     * pushes back, so a step away from one of them never left it. When the keys walk away from one surface and
     * the other still holds the player, that surface's press is dropped for this move.
     */
    private static Vec3 leaveCorner(Vec3 v, double[] in) {
        boolean leaveY = GravityFrame.leaves(in[1], ySide), leaveZ = GravityFrame.leaves(in[2], zSide);
        if (leaveY == leaveZ) return v;
        leftY = leaveY;
        leftZ = leaveZ;
        return leaveY ? new Vec3(v.x, in[1], v.z) : new Vec3(v.x, v.y, in[2]);
    }

    /** The corner surface this move walks away from ({@link #leaveCorner}); the sneak guard lets go of it. */
    private static boolean leftY, leftZ;

    /** Ticks a sneaking player stays guarded after the last tick they counted as standing. */
    private static final int SNEAK_HOLD_TICKS = 6;
    private static int sneakAirTicks = SNEAK_HOLD_TICKS + 1;
    /** The surfaces the sneak guard holds the player to this move (none when it is not guarding). */
    private static boolean heldOnY, heldOnZ;
    private static double heldYSide, heldZSide;
    private static boolean guarding;

    /**
     * The sneak guard for this move. Standing flickers off for a tick now and then on a moving train (the move
     * was not stopped by the surface that tick); the guard used to be skipped on those ticks. The surfaces last
     * stood on are kept for {@link #SNEAK_HOLD_TICKS} ticks while they are still right against the player, and
     * guarded the same way.
     */
    private static Vec3 guardSneak(LocalPlayer player, Vec3 v) {
        guarding = false;
        if (!player.isShiftKeyDown()) {
            sneakAirTicks = SNEAK_HOLD_TICKS + 1;
            return v;
        }
        if (grounded) {
            sneakAirTicks = 0;
            heldOnY = onY && !leftY;
            heldOnZ = onZ && !leftZ;
            heldYSide = ySide;
            heldZSide = zSide;
        } else if (++sneakAirTicks > SNEAK_HOLD_TICKS || !(heldOnY || heldOnZ)) {
            return v;
        }
        if (!supported(player, 0.0, 0.0, 0.0)) return v;
        guarding = true;
        return sneakGuard(player, v);
    }

    /**
     * After a guarded sneaking move: if the move itself carried the player off the surfaces they were held to,
     * put them back where it started along those surfaces. The guard only cuts back the move that was asked
     * for; on a train the move also slides the player by what they kept of the train's speed whenever the
     * train's own motion stutters, a little each time and always forward, so a player holding still at an edge
     * crept off it.
     */
    private static void holdAfterMove(LocalPlayer player, Vec3 before) {
        if (!guarding || supported(player, 0.0, 0.0, 0.0)) return;
        Vec3 now = player.position();
        player.setPos(before.x, heldOnY ? now.y : before.y, heldOnZ ? now.z : before.z);
    }

    /** True only during {@link #move}'s own {@code player.move}, so vanilla's edge guard stands aside for it. */
    private static boolean movingInFrame;

    public static boolean isMovingInFrame() {
        return movingInFrame;
    }

    /** Steps a sneaking move is cut back by while it would leave a surface, as vanilla's edge guard does. */
    private static final double SNEAK_STEP = 0.05;
    /**
     * How far past a surface the sneak guard looks for it: a step's height, as vanilla's guard looks down. Much
     * thinner and Sable never reports the train's deck under it (its test needs a real overlap), so sneaking on
     * the train froze in place.
     */
    private static final double SNEAK_PROBE = 0.6;

    /**
     * Sneaking keeps the player on the surfaces they stand on, whichever way gravity points: the move along
     * them is cut back, axis by axis like vanilla's {@code maybeBackOffFromEdge}, until every surface stood on
     * is still under the player at the end of it. So they can't step off an edge, or from one surface onto
     * another. Vanilla's own guard only looks straight down and is skipped while this one runs
     * ({@code PlayerSneakGravityMixin}).
     */
    private static Vec3 sneakGuard(LocalPlayer player, Vec3 v) {
        boolean freeY = !heldOnY, freeZ = !heldOnZ;
        double x = v.x, y = freeY ? v.y : 0.0, z = freeZ ? v.z : 0.0;
        double ny = freeY ? 0.0 : v.y, nz = freeZ ? 0.0 : v.z;
        x = backOff(player, x, 0);
        if (freeY) y = backOff(player, y, 1);
        if (freeZ) z = backOff(player, z, 2);
        while ((x != 0.0 || y != 0.0 || z != 0.0) && !supported(player, x, y, z)) {
            x = shrink(x);
            y = shrink(y);
            z = shrink(z);
        }
        return new Vec3(x, ny + y, nz + z);
    }

    /** One axis of the guard: {@code amount} along axis {@code axis} (0 X, 1 Y, 2 Z), cut back until supported. */
    private static double backOff(LocalPlayer player, double amount, int axis) {
        double a = amount;
        while (a != 0.0 && !supported(player, axis == 0 ? a : 0.0, axis == 1 ? a : 0.0, axis == 2 ? a : 0.0)) {
            a = shrink(a);
        }
        return a;
    }

    private static double shrink(double a) {
        if (Math.abs(a) <= SNEAK_STEP) return 0.0;
        return a - Math.signum(a) * SNEAK_STEP;
    }

    /** How much of the player's box must still be over a surface for the sneak guard to count it as under them. */
    private static final double SNEAK_MARGIN = 0.05;

    /** True when, moved by {@code (dx, dy, dz)}, every surface the guard holds the player to is still right against them. */
    private static boolean supported(LocalPlayer player, double dx, double dy, double dz) {
        AABB b = player.getBoundingBox().move(dx, dy, dz);
        double m = SNEAK_MARGIN;
        if (heldOnY && !touches(player, heldYSide < 0
                ? new AABB(b.minX + m, b.minY - SNEAK_PROBE, b.minZ + m, b.maxX - m, b.minY, b.maxZ - m)
                : new AABB(b.minX + m, b.maxY, b.minZ + m, b.maxX - m, b.maxY + SNEAK_PROBE, b.maxZ - m))) return false;
        if (heldOnZ && !touches(player, heldZSide < 0
                ? new AABB(b.minX + m, b.minY + m, b.minZ - SNEAK_PROBE, b.maxX - m, b.maxY - m, b.minZ)
                : new AABB(b.minX + m, b.minY + m, b.maxZ, b.maxX - m, b.maxY - m, b.maxZ + SNEAK_PROBE))) return false;
        return true;
    }

    /**
     * True when {@code box} overlaps a block — the world's or a train's. The train's blocks are Sable's and
     * vanilla's {@code noCollision} cannot see them, so they are asked of Sable the way Sable's own edge guard
     * asks ({@code CanFallAtleastHelper}, Sable 2.0.6).
     */
    private static boolean touches(LocalPlayer player, AABB box) {
        if (!player.level().noCollision(player, box)) return true;
        return dev.ryanhcode.sable.mixinhelpers.CanFallAtleastHelper.canFallAtleastWithSubLevels(player.level(), box) != null;
    }

    /** Which sides stopped the move; ground is any of them walkable for this gravity. */
    private static void contacts(Vec3 wanted, Vec3 moved, double[] dir) {
        grounded = false;
        floorContact = false;
        onY = false;
        onZ = false;
        ySide = 0;
        zSide = 0;
        double[][] axes = {{wanted.x, moved.x, 1, 0, 0}, {wanted.y, moved.y, 0, 1, 0}, {wanted.z, moved.z, 0, 0, 1}};
        for (double[] a : axes) {
            if (Math.abs(a[0]) < EPS || Math.abs(a[1]) >= Math.abs(a[0]) - EPS) continue;
            double s = -Math.signum(a[0]);   // the face's normal points back against the move
            if (GravityFrame.walkable(s * a[2], s * a[3], s * a[4], dir)) {
                grounded = true;
                if (a[3] > 0) {
                    onY = true;
                    ySide = Math.signum(a[0]);
                }
                if (a[4] > 0) {
                    onZ = true;
                    zSide = Math.signum(a[0]);
                }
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
        bodyTheta = 0.0;
        bodyStarted = false;
        sneakAirTicks = SNEAK_HOLD_TICKS + 1;
        heldOnY = false;
        heldOnZ = false;
        guarding = false;
    }
}

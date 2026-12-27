package games.brennan.dungeontrain.compat;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3dc;

/**
 * Measures a spear charge's speeds in the frame of the train the attacker rides.
 *
 * <p>A VanillaBackport spear charge deals damage only when the attacker closes on the target fast
 * enough ({@code KineticWeapon#damageEntities}: relative speed along the look, 4.6 blocks/s for
 * every spear). It reads each entity's speed with {@code KineticWeapon.getMotion}, and on a Sable
 * train those readings are in different frames: a player's is their own movement with the carriage's
 * carry left out, while a mob's is its world position step, carry included. On a train at 2 blocks/s a
 * sprint toward the front closed at about 3.6 and never hurt a riding mob, and toward the back it got
 * a free 2 on top.</p>
 *
 * <p>So each reading is first put in world space (the carriage's velocity added back where the reading
 * left it out), then the attacker's carriage velocity is taken off. Riders on the same carriage compare
 * as if it stood still, and a mob off the train closes at the train's speed, as it really does.
 * Off a train both velocities are zero and the readings pass through unchanged.</p>
 */
public final class SpearChargeFrame {

    private static final double TICKS_PER_SECOND = 20.0;

    private SpearChargeFrame() {}

    /**
     * {@code known} (blocks/s, from {@code KineticWeapon.getMotion}) re-expressed in the attacker's
     * carriage frame.
     *
     * @param knownExcludesCarry whether {@code known} leaves out {@code ownCarriage}'s motion
     * @param ownCarriage        velocity of the carriage carrying the measured entity (blocks/s)
     * @param attackerCarriage   velocity of the carriage carrying the attacker (blocks/s)
     */
    public static Vec3 inAttackerFrame(Vec3 known, boolean knownExcludesCarry,
                                       Vec3 ownCarriage, Vec3 attackerCarriage) {
        Vec3 world = knownExcludesCarry ? known.add(ownCarriage) : known;
        return world.subtract(attackerCarriage);
    }

    /** {@link #inAttackerFrame} for a live entity measured by a spear charge from {@code attacker}. */
    public static Vec3 motion(Entity measured, Vec3 known, Entity attacker) {
        return inAttackerFrame(known, excludesCarry(measured),
            carriageVelocity(measured), carriageVelocity(attacker));
    }

    /**
     * A server player's reading is their client's own movement, which Sable leaves the carry out of
     * (a player standing on a moving carriage reads 0). An entity Sable keeps inside the carriage's plot
     * moves in plot space, so its step leaves the carry out as well. Every other reading is a world
     * position step, carry included.
     */
    private static boolean excludesCarry(Entity e) {
        if (e instanceof ServerPlayer && !e.isPassenger()) return true;
        return Sable.HELPER.getContaining(e) != null;
    }

    /**
     * Velocity of the carriage carrying {@code e} in blocks/s, or zero. Trains are rotation-locked, so
     * the carriage's position step over the last tick is its velocity everywhere on it (the same
     * reading as {@code SableImpactDamageGuard}). A parked carriage reads zero.
     */
    private static Vec3 carriageVelocity(Entity e) {
        SubLevel carriage = carriageOf(e);
        if (carriage == null) return Vec3.ZERO;
        Vector3dc now = carriage.logicalPose().position();
        Vector3dc last = carriage.lastPose().position();
        return new Vec3(now.x() - last.x(), now.y() - last.y(), now.z() - last.z()).scale(TICKS_PER_SECOND);
    }

    @Nullable
    private static SubLevel carriageOf(Entity e) {
        SubLevel tracking = Sable.HELPER.getTrackingSubLevel(e);
        return tracking != null ? tracking : Sable.HELPER.getContaining(e);
    }
}

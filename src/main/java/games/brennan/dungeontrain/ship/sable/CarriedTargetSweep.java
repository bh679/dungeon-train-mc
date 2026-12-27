package games.brennan.dungeontrain.ship.sable;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3dc;

import java.util.Optional;

/**
 * Closes the gap a moving carriage opens between two ticks of a projectile's path.
 *
 * <p>A projectile looks for targets along one tick's movement at a time, each tick starting where the last
 * one ended. Between the two, the carriage carries its mobs along. A shot toward the back of the train that
 * stopped just short of a mob has the mob carried onto it, so its next path starts inside the mob's box, and
 * {@link AABB#clip} only counts a path that crosses into a box. It went straight through: about 3% of arrows
 * and 7% of snowballs on a train at 2 blocks a second.</p>
 *
 * <p>Seen from the carriage, the next path should start where the last one ended, which is the carriage's
 * movement further along in world space. Only that missing stretch is added. A path that really did start
 * inside the mob (its own shot at launch, an arrow it already bounced off) still doesn't count.</p>
 *
 * <p>A throw slower than the train still travels forward in world space, and is left to vanilla: it can't be
 * told apart from a bounced arrow.</p>
 */
public final class CarriedTargetSweep {

    private static final double TICKS_PER_SECOND = 20.0;

    /** A carriage that moved further than this in one tick was placed there, not driven. */
    static final double MAX_STEP = 2.0 * DungeonTrainConfig.MAX_SPEED / TICKS_PER_SECOND;

    private CarriedTargetSweep() {}

    /** Where {@code projectile} met {@code target}, for a path that vanilla found no hit along. */
    public static Optional<Vec3> clip(Entity projectile, Entity target, AABB box, Vec3 from, Vec3 to) {
        // On its first tick a projectile has no earlier path to join up with.
        if (projectile.tickCount <= 1) return Optional.empty();
        Vec3 step = carriageStep(target);
        if (step.equals(Vec3.ZERO)) return Optional.empty();
        // A projectile kept in a plot moves with the carriage, so it has no gap.
        if (Sable.HELPER.getContaining(projectile) != null) return Optional.empty();
        return clip(box, from, to, step).filter(hit -> isOpen(projectile, from.add(step), hit));
    }

    /**
     * Whether no block stands in the added stretch. A mob pressed against a trapdoor or pane has a box that
     * reaches out of the far side, and the shot must still stop at the panel.
     */
    private static boolean isOpen(Entity projectile, Vec3 start, Vec3 hit) {
        return projectile.level().clip(new ClipContext(start, hit, ClipContext.Block.COLLIDER,
            ClipContext.Fluid.NONE, projectile)).getType() == HitResult.Type.MISS;
    }

    /** {@link AABB#clip} with the start moved to where the path ended last tick, as seen from the carriage. */
    static Optional<Vec3> clip(AABB box, Vec3 from, Vec3 to, Vec3 step) {
        if (step.lengthSqr() > MAX_STEP * MAX_STEP) return Optional.empty();
        // An arrow that bounced off the mob is slower than a fast train, which would carry the mob into it again.
        if (to.subtract(from).dot(step) > 0) return Optional.empty();
        return box.clip(from.add(step), to);
    }

    /** How far the carriage carrying {@code e} moved this tick; zero when parked or off the train. */
    private static Vec3 carriageStep(Entity e) {
        SubLevel carriage = Sable.HELPER.getTrackingSubLevel(e);
        if (carriage == null) return Vec3.ZERO;
        Vector3dc now = carriage.logicalPose().position();
        Vector3dc last = carriage.lastPose().position();
        return new Vec3(now.x() - last.x(), now.y() - last.y(), now.z() - last.z());
    }
}

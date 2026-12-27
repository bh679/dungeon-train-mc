package games.brennan.dungeontrain.ship.sable;

import dev.ryanhcode.sable.Sable;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Where a projectile's path ends when it meets a block, always in world space.
 *
 * <p>Vanilla projectiles clip blocks along one tick's movement, cut the path at the block hit, then look
 * for entities along what is left. On a Sable carriage that clip returns the block's location in plot
 * coordinates (x near 20.48M), so a shot with any carriage block within the same tick's travel behind the
 * mob (the wall behind it, the floor under it) searched along a path bent off toward the plot, and went
 * straight through the mob.</p>
 *
 * <p>Only the cut point goes through here. The block hit itself must keep its plot location: Sable's
 * {@code onHitBlock} redirects need it to stick an arrow in a carriage block.</p>
 */
public final class ProjectileRayCut {

    private ProjectileRayCut() {}

    /** A carriage block hit's current world position; a world hit comes back as it is. */
    public static Vec3 inWorld(Level level, Vec3 hitLocation) {
        return Sable.HELPER.projectOutOfSubLevel(level, hitLocation);
    }
}

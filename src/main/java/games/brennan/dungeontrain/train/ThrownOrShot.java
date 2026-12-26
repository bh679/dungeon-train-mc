package games.brennan.dungeontrain.train;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.EyeOfEnder;
import net.minecraft.world.entity.projectile.Projectile;

/**
 * Anything thrown or shot: pearls, arrows, tridents, potions, fireballs, fishing hooks. The train's
 * per-tick cleanups ({@link WedgedMobEjector} and the runway sweep in {@code TrainTickEvents}) leave
 * these alone.
 *
 * <p>Both sweeps judge by position only, so one flying past looks the same as a mob stuck in the floor
 * or standing on the track. A pearl thrown at the train was deleted in the open corner beside a flatbed
 * platform (inside the carriage group's box, but air), and its thrower was never moved (0.2836.0).</p>
 */
public final class ThrownOrShot {

    private ThrownOrShot() {}

    public static boolean is(Entity e) {
        return isType(e.getClass());
    }

    /** Registry-free seam for {@link #is}. An Eye of Ender is thrown too, but is not a {@link Projectile}. */
    static boolean isType(Class<?> type) {
        return Projectile.class.isAssignableFrom(type) || EyeOfEnder.class.isAssignableFrom(type);
    }
}

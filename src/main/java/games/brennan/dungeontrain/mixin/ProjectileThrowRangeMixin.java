package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.perks.effects.warlock.ThrowablesEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import com.llamalad7.mixinextras.sugar.Local;

/**
 * Throwables perk: a throw's own speed grows with points ({@link ThrowablesEvents#throwSpeedFactor}).
 *
 * <p>Scaled here, not on the finished velocity: vanilla adds the thrower's movement and Sable the train's
 * after this, and scaling those too would carry every throw off aim along a moving train.</p>
 */
@Mixin(Projectile.class)
public abstract class ProjectileThrowRangeMixin {

    /** {@code velocity}: the fourth float of {@code (shooter, x, y, z, velocity, inaccuracy)}. */
    @ModifyVariable(method = "shootFromRotation", at = @At("HEAD"), argsOnly = true, ordinal = 3)
    private float dungeontrain$throwFurther(float velocity, @Local(argsOnly = true) Entity shooter) {
        return velocity * ThrowablesEvents.throwSpeedFactor((Projectile) (Object) this, shooter);
    }
}

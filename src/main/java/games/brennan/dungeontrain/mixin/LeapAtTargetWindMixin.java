package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import games.brennan.dungeontrain.wind.MobWindSense;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.LeapAtTargetGoal;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** A deep spider (or anything else that leaps at its target) waits while the wind would carry it off the train. */
@Mixin(LeapAtTargetGoal.class)
public abstract class LeapAtTargetWindMixin {

    @Shadow @Final private Mob mob;
    @Shadow private LivingEntity target;
    @Shadow @Final private float yd;

    @ModifyReturnValue(method = "canUse", at = @At("RETURN"))
    private boolean dungeontrain$waitOutTheWind(boolean leaps) {
        if (!leaps || target == null) return leaps;
        // The speed vanilla's start() gives it.
        Vec3 toward = new Vec3(target.getX() - mob.getX(), 0.0, target.getZ() - mob.getZ());
        Vec3 own = toward.lengthSqr() > 1.0E-7 ? toward.normalize().scale(0.4) : Vec3.ZERO;
        Vec3 carried = mob.getDeltaMovement().scale(0.2);
        return MobWindSense.leanFor(mob, new Vec3(own.x + carried.x, yd, own.z + carried.z), own) == Vec3.ZERO;
    }
}

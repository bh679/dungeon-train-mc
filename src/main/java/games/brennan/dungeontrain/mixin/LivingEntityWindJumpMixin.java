package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import games.brennan.dungeontrain.wind.MobWindSense;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Deep mobs jump into the train's wind, and not at all when it would carry them off ({@link MobWindSense}). Wraps
 * the call rather than the method, so mobs with their own jump (slimes) are covered too. A jump not taken is asked
 * for again once vanilla's jump delay is over. Players are never mobs, so their jumps are untouched.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityWindJumpMixin {

    @WrapOperation(
            method = "aiStep",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;jumpFromGround()V"),
            require = 1
    )
    private void dungeontrain$jumpIntoTheWind(LivingEntity self, Operation<Void> jump) {
        if (!(self instanceof Mob mob) || self.level().isClientSide) {
            jump.call(self);
            return;
        }
        Vec3 before = mob.getDeltaMovement();
        Vec3 lean = MobWindSense.leanFor(mob, new Vec3(before.x, MobWindSense.jumpSpeed(mob), before.z));
        if (lean == null) return;
        jump.call(self);
        if (lean != Vec3.ZERO) mob.addDeltaMovement(lean);
    }
}

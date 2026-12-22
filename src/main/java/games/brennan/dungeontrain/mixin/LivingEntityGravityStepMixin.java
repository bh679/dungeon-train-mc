package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.worldgen.GravityBody;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * No step-up while a player stands on a wall or the ceiling ({@link GravityBody}): vanilla steps up toward
 * world up, which is sideways or down for them.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityGravityStepMixin {

    @Inject(method = "maxUpStep", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$noStepOffTheFloor(CallbackInfoReturnable<Float> cir) {
        if ((Object) this instanceof Player p && GravityBody.axis(GravityBody.bodyTheta(p)) != 0) cir.setReturnValue(0.0f);
    }
}

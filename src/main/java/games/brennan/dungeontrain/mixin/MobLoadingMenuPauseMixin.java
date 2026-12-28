package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.event.LoadingMenuMobPause;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Mobs on the train neither think nor burn in daylight behind the join loading menu ({@link LoadingMenuMobPause}). */
@Mixin(Mob.class)
public abstract class MobLoadingMenuPauseMixin {

    @Inject(method = "serverAiStep", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$standStill(CallbackInfo ci) {
        Mob self = (Mob) (Object) this;
        if (!LoadingMenuMobPause.isPaused(self)) return;
        // Whatever it was last told to do would otherwise carry on being applied by aiStep.
        self.setXxa(0.0f);
        self.setYya(0.0f);
        self.setZza(0.0f);
        self.setJumping(false);
        ci.cancel();
    }

    @Inject(method = "isSunBurnTick", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$noSunburn(CallbackInfoReturnable<Boolean> cir) {
        if (LoadingMenuMobPause.isPaused((Mob) (Object) this)) cir.setReturnValue(false);
    }
}

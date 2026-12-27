package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.combat.DeadMobHealthGuard;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Ignores health given to a mob after it died; see {@link DeadMobHealthGuard}. */
@Mixin(LivingEntity.class)
public abstract class LivingEntityDeadHealthGuardMixin {

    @Shadow protected boolean dead;

    @Inject(method = "setHealth", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$keepDeadMobDead(float health, CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (!DeadMobHealthGuard.refuses(self instanceof Player, dead, health)) return;
        DeadMobHealthGuard.logRefused(self, health);
        ci.cancel();
    }
}

package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.perks.effects.warlock.minion.Minions;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A summoned zombie or skeleton follows its owner by day, so daylight doesn't burn it. */
@Mixin(Mob.class)
public abstract class MinionSunlightMixin {

    @Inject(method = "isSunBurnTick", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$minionsDontBurn(CallbackInfoReturnable<Boolean> cir) {
        if (Minions.isMinion((Mob) (Object) this)) cir.setReturnValue(false);
    }
}

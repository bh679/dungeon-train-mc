package games.brennan.dungeontrain.mixin.vanillabackport;

import com.blackgear.vanillabackport.common.level.entities.mob.monster.creaking.Creaking;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import games.brennan.dungeontrain.compat.CreakingWatchers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A Creaking also freezes while a PlayerMob is looking at it ({@link CreakingWatchers}). Its own check
 * only knows real players; what follows from a "no" (stopping, the freeze sound, the pose) is unchanged.
 */
@Mixin(value = Creaking.class, remap = false)
public abstract class CreakingWatchedMixin {

    @ModifyReturnValue(method = "checkCanMove", at = @At("RETURN"))
    private boolean dungeontrain$freezeForPlayerMobs(boolean canMove) {
        return canMove && !CreakingWatchers.isWatchedByPlayerMob((Creaking) (Object) this);
    }
}

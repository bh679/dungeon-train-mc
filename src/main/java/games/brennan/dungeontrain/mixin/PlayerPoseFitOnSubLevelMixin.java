package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.ship.sable.SubLevelPoseFit;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Lets {@link SubLevelPoseFit} answer "does this pose fit?" for a player who turned Train Crawl
 * off. At the head, ahead of Sable's own wrap of the same check, so the two mods' mixin order does
 * not matter. With the option on nothing is returned here and the method runs as before.
 */
@Mixin(Player.class)
public abstract class PlayerPoseFitOnSubLevelMixin {

    @Inject(method = "canPlayerFitWithinBlocksAndEntitiesWhen", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$fitBesideTrain(Pose pose, CallbackInfoReturnable<Boolean> cir) {
        Boolean fits = SubLevelPoseFit.fits((Player) (Object) this, pose);
        if (fits != null) cir.setReturnValue(fits);
    }
}

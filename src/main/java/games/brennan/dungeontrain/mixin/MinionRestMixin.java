package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.perks.effects.warlock.minion.Minions;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Your own summoned minions don't keep you out of bed. */
@Mixin(Monster.class)
public abstract class MinionRestMixin {

    @Inject(method = "isPreventingPlayerRest", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$ownMinionsLetYouRest(Player player, CallbackInfoReturnable<Boolean> cir) {
        if (player.getUUID().equals(Minions.ownerOf((Monster) (Object) this))) cir.setReturnValue(false);
    }
}

package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.event.friendly.FriendlyFire;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Ravager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A converted ravager's roar doesn't throw its player's friends: vanilla pushes even when the damage was refused. */
@Mixin(Ravager.class)
public abstract class RavagerRoarFriendMixin {

    @Inject(method = "strongKnockback", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$roarSparesFriends(Entity thrown, CallbackInfo ci) {
        if (FriendlyFire.isBlocked((Ravager) (Object) this, thrown)) ci.cancel();
    }
}

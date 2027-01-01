package games.brennan.dungeontrain.mixin.client;

import games.brennan.dungeontrain.client.nap.party.FriendReboard;
import net.minecraft.client.server.LanServerPinger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * This world's LAN announcement also says which run it is, so a friend with that run saved finds it again
 * whatever address or port it is on now. Games that don't know the extra part skip it.
 */
@Mixin(LanServerPinger.class)
public abstract class LanServerPingerRunMixin {

    @Inject(method = "createPingString", at = @At("RETURN"), cancellable = true)
    private static void dungeontrain$nameRun(String motd, String address, CallbackInfoReturnable<String> cir) {
        cir.setReturnValue(cir.getReturnValue() + FriendReboard.announcement());
    }
}

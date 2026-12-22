package games.brennan.dungeontrain.mixin.client;

import games.brennan.dungeontrain.client.GravityWalk;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Mouse look in the gravity frame: while gravity rolls the local player's mouse turns their local look
 * ({@link GravityWalk#turn}), and their world rotation follows it, instead of vanilla turning world yaw/pitch.
 */
@Mixin(Entity.class)
public abstract class EntityTurnGravityMixin {

    @Inject(method = "turn", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$turnInGravityFrame(double yRot, double xRot, CallbackInfo ci) {
        if ((Object) this instanceof LocalPlayer player && GravityWalk.turn(player, yRot, xRot)) ci.cancel();
    }
}

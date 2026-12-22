package games.brennan.dungeontrain.mixin.client;

import games.brennan.dungeontrain.client.GravityWalk;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * While gravity rolls, sneaking's edge guard is {@link GravityWalk}'s, which keeps the player on whatever
 * surface they stand on; vanilla's (and Sable's) only look straight down, so they would stop a player on a wall
 * or the ceiling for the wrong reason. Runs ahead of Sable's guard on the same method (priority 500).
 */
@Mixin(value = Player.class, priority = 500)
public abstract class PlayerSneakGravityMixin {

    @Inject(method = "maybeBackOffFromEdge", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$gravitySneakGuard(Vec3 vec, MoverType mover, CallbackInfoReturnable<Vec3> cir) {
        if ((Object) this instanceof LocalPlayer && GravityWalk.isMovingInFrame()) cir.setReturnValue(vec);
    }
}

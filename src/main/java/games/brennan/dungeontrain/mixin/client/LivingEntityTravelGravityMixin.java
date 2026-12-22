package games.brennan.dungeontrain.mixin.client;

import games.brennan.dungeontrain.client.GravityWalk;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * On-foot movement in the gravity frame: while gravity rolls the local player's move ({@link GravityWalk#move})
 * replaces vanilla's {@code handleRelativeFrictionAndCalculateMovement}, and at the end of {@code travel} its
 * drag and gravity replace vanilla's world-down ones ({@link GravityWalk#finishTravel}). The rest of
 * {@code travel} runs as normal, so Sable's own hook at its end still carries the player with the train.
 * Swimming, lava, gliding, flying and ladders stay vanilla's.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityTravelGravityMixin {

    @Inject(method = "handleRelativeFrictionAndCalculateMovement", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$moveInGravityFrame(Vec3 input, float friction, CallbackInfoReturnable<Vec3> cir) {
        if (!((Object) this instanceof LocalPlayer player)) return;
        Vec3 moved = GravityWalk.move(player, input);
        if (moved != null) cir.setReturnValue(moved);
    }

    @Inject(method = "travel", at = @At("RETURN"))
    private void dungeontrain$finishTravelInGravityFrame(Vec3 input, CallbackInfo ci) {
        if ((Object) this instanceof LocalPlayer player) GravityWalk.finishTravel(player);
    }
}

package games.brennan.dungeontrain.mixin.client;

import games.brennan.dungeontrain.client.GravityWalk;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * On-foot movement in the gravity frame: while gravity rolls the local player walks, stands and falls by
 * {@link GravityWalk#travel} — on floors, walls or ceilings — instead of vanilla's world-down travel.
 * Swimming, lava, gliding, flying and ladders stay vanilla's.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityTravelGravityMixin {

    @Inject(method = "travel", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$travelInGravityFrame(Vec3 input, CallbackInfo ci) {
        if ((Object) this instanceof LocalPlayer player && GravityWalk.travel(player, input)) ci.cancel();
    }
}

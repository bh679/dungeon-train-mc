package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.worldgen.GravityBody;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * "Is there room to stand, crouch or swim here?" asked of the box the player would really have while gravity
 * rolls ({@link GravityBody}): resized about their feet, as {@code EntityGravityResizeMixin} resizes it. Vanilla
 * asks of an upright box above the feet, so on a ceiling it found no room to stand and laid the player down to
 * swim.
 */
@Mixin(Player.class)
public abstract class PlayerGravityPoseFitMixin {

    @Inject(method = "canPlayerFitWithinBlocksAndEntitiesWhen", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$fitInGravityFrame(Pose pose, CallbackInfoReturnable<Boolean> cir) {
        Player p = (Player) (Object) this;
        double theta = GravityBody.bodyTheta(p);
        if (theta == 0.0) return;
        EntityDimensions dims = p.getDimensions(pose);
        Vec3 feet = p.position().add(GravityBody.feetOffset(p.getBbWidth(), p.getBbHeight(), theta));
        Vec3 pos = feet.subtract(GravityBody.feetOffset(dims.width(), dims.height(), theta));
        cir.setReturnValue(p.level().noCollision(p, GravityBody.box(pos, dims.width(), dims.height(), theta).deflate(1.0E-7)));
    }
}

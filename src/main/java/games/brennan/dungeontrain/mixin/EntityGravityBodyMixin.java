package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.worldgen.GravityBody;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A player's hitbox and eyes follow gravity while it rolls ({@link GravityBody}): the box lies along the
 * nearest of the four directions around the track, and the eyes sit toward "up". Both sides, so collisions,
 * reach checks and aiming agree between the server and the client.
 */
@Mixin(Entity.class)
public abstract class EntityGravityBodyMixin {

    @Inject(method = "makeBoundingBox", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$gravityBox(CallbackInfoReturnable<AABB> cir) {
        if (!((Object) this instanceof Player p)) return;
        double theta = GravityBody.theta(p);
        int a = GravityBody.axis(theta);
        if (a == 0) return;
        cir.setReturnValue(GravityBody.box(p.position(), p.getBbWidth(), p.getBbHeight(), a));
    }

    @Inject(method = "getEyePosition()Lnet/minecraft/world/phys/Vec3;", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$gravityEye(CallbackInfoReturnable<Vec3> cir) {
        if (!((Object) this instanceof Player p)) return;
        double theta = GravityBody.theta(p);
        if (theta == 0.0) return;
        cir.setReturnValue(GravityBody.eye(p.position(), p.getBbWidth(), p.getBbHeight(), p.getEyeHeight(), theta));
    }

    @Inject(method = "getEyePosition(F)Lnet/minecraft/world/phys/Vec3;", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$gravityEyeLerped(float partialTick, CallbackInfoReturnable<Vec3> cir) {
        if (!((Object) this instanceof Player p)) return;
        double theta = GravityBody.theta(p);
        if (theta == 0.0) return;
        Vec3 feet = new Vec3(Mth.lerp(partialTick, p.xo, p.getX()), Mth.lerp(partialTick, p.yo, p.getY()), Mth.lerp(partialTick, p.zo, p.getZ()));
        cir.setReturnValue(GravityBody.eye(feet, p.getBbWidth(), p.getBbHeight(), p.getEyeHeight(), theta));
    }

    @Inject(method = "getEyeY", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$gravityEyeY(CallbackInfoReturnable<Double> cir) {
        if (!((Object) this instanceof Player p)) return;
        double theta = GravityBody.theta(p);
        if (theta == 0.0) return;
        cir.setReturnValue(GravityBody.eye(p.position(), p.getBbWidth(), p.getBbHeight(), p.getEyeHeight(), theta).y);
    }
}

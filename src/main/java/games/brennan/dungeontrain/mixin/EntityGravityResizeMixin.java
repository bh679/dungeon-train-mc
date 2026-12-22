package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.worldgen.GravityBody;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Crouching, standing and swimming resize a player's hitbox. Vanilla keeps the box's bottom where it is, which is
 * right only while gravity points down. While gravity rolls ({@link GravityBody}) the player is moved so their
 * feet stay put instead: crouching on a wall or the ceiling stays on it, and standing up again grows away from
 * it rather than into it.
 */
@Mixin(Entity.class)
public abstract class EntityGravityResizeMixin {

    @Unique private Vec3 dungeontrain$feetBefore;
    @Unique private double dungeontrain$thetaBefore;

    @Inject(method = "refreshDimensions", at = @At("HEAD"))
    private void dungeontrain$rememberFeet(CallbackInfo ci) {
        dungeontrain$feetBefore = null;
        if (!((Object) this instanceof Player p)) return;
        double theta = GravityBody.bodyTheta(p);
        if (theta == 0.0) return;
        dungeontrain$thetaBefore = theta;
        dungeontrain$feetBefore = p.position().add(GravityBody.feetOffset(p.getBbWidth(), p.getBbHeight(), theta));
    }

    @Inject(method = "refreshDimensions", at = @At("TAIL"))
    private void dungeontrain$keepFeet(CallbackInfo ci) {
        Vec3 feet = dungeontrain$feetBefore;
        dungeontrain$feetBefore = null;
        if (feet == null || !((Object) this instanceof Player p)) return;
        Vec3 pos = feet.subtract(GravityBody.feetOffset(p.getBbWidth(), p.getBbHeight(), dungeontrain$thetaBefore));
        Vec3 d = pos.subtract(p.position());
        if (d.lengthSqr() < 1e-12) return;
        p.setPos(pos);
        p.xo += d.x;
        p.yo += d.y;
        p.zo += d.z;
        p.xOld += d.x;
        p.yOld += d.y;
        p.zOld += d.z;
    }
}

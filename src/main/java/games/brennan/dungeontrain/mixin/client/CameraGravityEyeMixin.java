package games.brennan.dungeontrain.mixin.client;

import games.brennan.dungeontrain.worldgen.GravityBody;
import net.minecraft.client.Camera;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The camera sits at a player's turned eyes while gravity rolls ({@link GravityBody#eye}): vanilla puts it
 * straight above the feet. Moved by the difference, so third-person distance is kept.
 */
@Mixin(Camera.class)
public abstract class CameraGravityEyeMixin {

    @Shadow public abstract Vec3 getPosition();

    @Shadow protected abstract void setPosition(Vec3 pos);

    @Inject(method = "setup", at = @At("TAIL"))
    private void dungeontrain$cameraAtGravityEye(BlockGetter level, Entity entity, boolean detached, boolean mirror,
                                                 float partialTick, CallbackInfo ci) {
        if (!(entity instanceof Player p)) return;
        if (GravityBody.bodyTheta(p) == 0.0) return;
        Vec3 feet = new Vec3(Mth.lerp(partialTick, p.xo, p.getX()), Mth.lerp(partialTick, p.yo, p.getY()), Mth.lerp(partialTick, p.zo, p.getZ()));
        Vec3 vanilla = feet.add(0.0, p.getEyeHeight(), 0.0);
        setPosition(getPosition().add(p.getEyePosition(partialTick).subtract(vanilla)));
    }
}

package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.ship.sable.PoseAnchor;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Remembers where a server player stood before their own tick moved them. The server moves a
 * player by their velocity inside {@code doTick}, picks the pose there, and only afterwards snaps
 * them back to the client's position; {@code SubLevelPoseFit} judges the pose at this spot.
 */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerPoseAnchorMixin implements PoseAnchor {

    @Unique
    private Vec3 dungeontrain$confirmedPosition;

    @Inject(method = "doTick", at = @At("HEAD"))
    private void dungeontrain$holdConfirmedPosition(CallbackInfo ci) {
        this.dungeontrain$confirmedPosition = ((ServerPlayer) (Object) this).position();
    }

    @Inject(method = "doTick", at = @At("RETURN"))
    private void dungeontrain$releaseConfirmedPosition(CallbackInfo ci) {
        this.dungeontrain$confirmedPosition = null;
    }

    @Override
    public Vec3 dungeontrain$confirmedPosition() {
        return this.dungeontrain$confirmedPosition;
    }
}

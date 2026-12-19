package games.brennan.dungeontrain.mixin.client;

import games.brennan.dungeontrain.client.FarTeleportSnap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Gives {@link FarTeleportSnap} each entity teleport before it is smoothed.
 *
 * <p>Injected at {@code syncPacketPositionCodec}: past {@code ensureRunningOnSameThread}, so on the
 * client thread, and ahead of {@code lerpTo}, where Sable's own hook takes over and cancels.
 * Recheck Sable's {@code ClientPacketListenerMixin} on a Sable bump.</p>
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerFarTeleportMixin {

    @Shadow private ClientLevel level;

    @Inject(method = "handleTeleportEntity", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/Entity;syncPacketPositionCodec(DDD)V"))
    private void dungeontrain$placeFarTeleportsAtOnce(ClientboundTeleportEntityPacket packet, CallbackInfo ci) {
        Entity entity = level.getEntity(packet.getId());
        if (entity == null) return;
        FarTeleportSnap.beforeTeleport(entity, new Vec3(packet.getX(), packet.getY(), packet.getZ()));
    }
}

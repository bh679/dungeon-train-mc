package games.brennan.dungeontrain.mixin.client;

import games.brennan.dungeontrain.client.UnseenAttackerLog;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hands each damage packet's raw attacker ids to {@link UnseenAttackerLog}. This is the only place
 * they are visible: past here vanilla resolves them to entities and a missing one becomes "nobody".
 *
 * <p>Injected at {@code getEntity}, past {@code ensureRunningOnSameThread}, so on the client
 * thread. Read-only.</p>
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerUnseenAttackerMixin {

    @Shadow private ClientLevel level;

    @Inject(method = "handleDamageEvent", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/multiplayer/ClientLevel;getEntity(I)Lnet/minecraft/world/entity/Entity;"))
    private void dungeontrain$logUnseenAttacker(ClientboundDamageEventPacket packet, CallbackInfo ci) {
        UnseenAttackerLog.onDamage(level, packet.entityId(), packet.sourceCauseId(), packet.sourceDirectId());
    }
}

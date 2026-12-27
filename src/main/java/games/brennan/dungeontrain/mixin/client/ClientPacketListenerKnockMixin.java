package games.brennan.dungeontrain.mixin.client;

import games.brennan.dungeontrain.client.TrainCrawlEntryClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tells {@link TrainCrawlEntryClient} when the server throws the local player about: a hit, a shove
 * or a blast. At the tail, which only the game thread reaches.
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerKnockMixin {

    @Inject(method = "handleSetEntityMotion", at = @At("TAIL"))
    private void dungeontrain$noteHit(ClientboundSetEntityMotionPacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || packet.getId() != mc.player.getId()) return;
        TrainCrawlEntryClient.onPushed(packet.getXa(), packet.getYa(), packet.getZa());
    }

    @Inject(method = "handleExplosion", at = @At("TAIL"))
    private void dungeontrain$noteBlast(ClientboundExplodePacket packet, CallbackInfo ci) {
        TrainCrawlEntryClient.onPushed(packet.getKnockbackX(), packet.getKnockbackY(), packet.getKnockbackZ());
    }
}

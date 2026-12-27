package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import games.brennan.dungeontrain.chest.ChestGuard;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Tells {@link ChestGuard} when the game is handling a player's own click, which is how an Ender Chest may change. */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ContainerClickGuardMixin {

    @Shadow
    public ServerPlayer player;

    @WrapMethod(method = "handleContainerClick")
    private void dungeontrain$guardClick(ServerboundContainerClickPacket packet, Operation<Void> original) {
        // First called on the network thread, where vanilla only hands it over to the server's.
        if (!this.player.serverLevel().getServer().isSameThread()) {
            original.call(packet);
            return;
        }
        ChestGuard.click(this.player, () -> original.call(packet));
    }
}

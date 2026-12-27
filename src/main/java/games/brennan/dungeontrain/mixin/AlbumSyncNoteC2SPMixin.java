package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.compat.photo.album.PhotoCredit;
import io.github.mortuusars.exposure.network.packet.serverbound.AlbumSyncNoteC2SP;
import io.github.mortuusars.exposure.world.inventory.AlbumMenu;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A credited photo's caption ("Photo by Steve", {@code PhotoCredit}) cannot be changed. The client
 * never sends a change for it ({@code client.AlbumScreenCreditMixin}); this refuses one a modified
 * client sends anyway.
 */
@Mixin(value = AlbumSyncNoteC2SP.class, remap = false)
public abstract class AlbumSyncNoteC2SPMixin {

    @Shadow @Final private int pageIndex;

    @Inject(method = "handle", at = @At("HEAD"), cancellable = true, require = 0)
    private void dungeontrain$keepCredit(PacketFlow flow, Player player, CallbackInfoReturnable<Boolean> cir) {
        if (player != null && player.containerMenu instanceof AlbumMenu menu && PhotoCredit.isLocked(menu, pageIndex)) {
            cir.setReturnValue(true);
        }
    }
}

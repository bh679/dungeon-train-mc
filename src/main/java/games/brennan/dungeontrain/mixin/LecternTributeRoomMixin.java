package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.portal.tribute.TributeRoomRegistry;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.LecternMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A book on a lectern in a tribute room on the live train can be read and not taken: the room is look-only
 * ({@code TributeRoomGuard}), and a lectern's Take Book button is the one way past that rule's container check.
 */
@Mixin(LecternMenu.class)
public abstract class LecternTributeRoomMixin {

    @Inject(method = "clickMenuButton", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$bookStaysInTributeRoom(Player player, int id, CallbackInfoReturnable<Boolean> cir) {
        if (id != LecternMenu.BUTTON_TAKE_BOOK || player.level().isClientSide()) return;
        if (TributeRoomRegistry.at(player.level().dimension(), player.blockPosition()) != null) cir.setReturnValue(false);
    }
}

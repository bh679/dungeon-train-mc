package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.portal.tribute.LecternAt;
import games.brennan.dungeontrain.portal.tribute.TributeRoomRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.LecternMenu;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A book on a lectern in a tribute room on the live train can be read and not taken: the room is look-only
 * ({@code TributeRoomGuard}), and a lectern's Take Book button is the one way past that rule. Judged where the
 * lectern stands ({@code LecternBlockEntityPosMixin} tells the menu), so stepping out of the room doesn't free it.
 */
@Mixin(LecternMenu.class)
public abstract class LecternTributeRoomMixin implements LecternAt {

    @Unique
    @Nullable
    private BlockPos dungeontrain$lecternPos;

    @Override
    public @Nullable BlockPos dungeontrain$lecternPos() {
        return dungeontrain$lecternPos;
    }

    @Override
    public void dungeontrain$setLecternPos(BlockPos pos) {
        dungeontrain$lecternPos = pos.immutable();
    }

    @Inject(method = "clickMenuButton", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$bookStaysInTributeRoom(Player player, int id, CallbackInfoReturnable<Boolean> cir) {
        if (id != LecternMenu.BUTTON_TAKE_BOOK || player.level().isClientSide()) return;
        if (TributeRoomRegistry.isEmpty()) return;
        var dimension = player.level().dimension();
        BlockPos lectern = dungeontrain$lecternPos;
        boolean inRoom = (lectern != null && TributeRoomRegistry.at(dimension, lectern) != null)
            || TributeRoomRegistry.at(dimension, player.blockPosition()) != null;
        if (inRoom) cir.setReturnValue(false);
    }
}

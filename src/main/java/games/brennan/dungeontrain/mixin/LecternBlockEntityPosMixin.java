package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.portal.tribute.LecternAt;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Tells a lectern's screen where its lectern stands, for {@code LecternTributeRoomMixin}. */
@Mixin(LecternBlockEntity.class)
public abstract class LecternBlockEntityPosMixin extends BlockEntity {

    private LecternBlockEntityPosMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Inject(method = "createMenu", at = @At("RETURN"))
    private void dungeontrain$tellMenuWhere(int id, Inventory inventory, Player player,
                                            CallbackInfoReturnable<AbstractContainerMenu> cir) {
        if (cir.getReturnValue() instanceof LecternAt menu) menu.dungeontrain$setLecternPos(getBlockPos());
    }
}

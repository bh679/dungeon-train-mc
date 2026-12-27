package games.brennan.dungeontrain.mixin.betterend;

import games.brennan.dungeontrain.portal.tribute.TributeRoomPedestals;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import org.betterx.betterend.blocks.basis.PedestalBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A full pedestal in a tribute room standing on the train keeps its item and its shape whatever lands on it. BetterEnd
 * throws the item off when a block comes to rest on top (falling sand is no player's placement, so no event refuses
 * it), and the item would then be on the floor and still in the stored room.
 */
@Mixin(value = PedestalBlock.class, remap = false)
public abstract class BetterEndPedestalKeepsItemMixin {

    @Inject(method = "updateShape", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$keepItemInTributeRoom(BlockState state, Direction side, BlockState neighbour, LevelAccessor level,
                                                    BlockPos pos, BlockPos neighbourPos, CallbackInfoReturnable<BlockState> cir) {
        if (TributeRoomPedestals.keepsItem(level, pos)) cir.setReturnValue(state);
    }
}

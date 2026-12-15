package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.tribute.TributeRoomHoppers;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.BooleanSupplier;

/**
 * Stops hoppers in (or reaching into) a tribute room on the live train: see {@link TributeRoomHoppers}.
 * {@code tryMoveItems} is the one way a hopper block moves anything, from its own tick and from items
 * landing on it alike, so cancelling it here stops both.
 *
 * <p>Also shortens the wait after a move for the hopper under a death visitor's Ender Chest
 * ({@link TributeRoomHoppers#fast}); every other hopper keeps vanilla's.</p>
 */
@Mixin(HopperBlockEntity.class)
public abstract class HopperTributeRoomMixin {

    @Inject(method = "tryMoveItems", at = @At("HEAD"), cancellable = true)
    private static void dungeontrain$frozenInLiveTributeRoom(Level level, BlockPos pos, BlockState state,
            HopperBlockEntity hopper, BooleanSupplier validator, CallbackInfoReturnable<Boolean> cir) {
        if (!state.hasProperty(HopperBlock.FACING)) return;
        if (TributeRoomHoppers.frozen(level, pos, state.getValue(HopperBlock.FACING))) cir.setReturnValue(false);
    }

    @Inject(method = "tryMoveItems", at = @At("RETURN"))
    private static void dungeontrain$fastUnderVisitedEnderChest(Level level, BlockPos pos, BlockState state,
            HopperBlockEntity hopper, BooleanSupplier validator, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && TributeRoomHoppers.fast(level, pos)) {
            hopper.setCooldown(TributeRoomHoppers.FAST_COOLDOWN_TICKS);
        }
    }
}

package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import games.brennan.dungeontrain.event.UpsideDownFallUpCredit;
import games.brennan.dungeontrain.worldgen.UpsideDownGravity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Upside-down gravity for {@link FallingBlock} (sand, gravel, concrete powder, anvils…).
 *
 * <ul>
 *   <li><b>Frozen until the flip:</b> while the chunk still waits for its deferred mirror, the fall check
 *       reports "supported" and the tick is recorded — so worldgen's persisted ticks can't drop blocks
 *       through the un-flipped terrain. The mirror replays it at the block's reflected position.</li>
 *   <li><b>Falls up:</b> in the band / entry lead-in the support cell is the one <em>above</em>, so the
 *       block only falls (up — see {@code FallingBlockEntityUpsideDownMixin}) when the cell above is free.</li>
 *   <li><b>On a carriage in that zone:</b> {@link UpsideDownGravity#shipBlockFalls} decides, so a block a
 *       player places rises and the room's own blocks stay.</li>
 * </ul>
 * Rules live in {@link UpsideDownGravity}. Server-only by construction ({@code tick} takes a
 * {@link ServerLevel}).
 */
@Mixin(FallingBlock.class)
public class FallingBlockUpsideDownMixin {

    @WrapOperation(method = "tick",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;"))
    private BlockPos dungeontrain$gravitySupport(BlockPos pos, Operation<BlockPos> original,
            @Local(argsOnly = true) ServerLevel level) {
        if (UpsideDownGravity.isReversedBlock(level, pos)) return UpsideDownGravity.supportPos(pos, true);
        return original.call(pos);
    }

    @WrapOperation(method = "tick",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/FallingBlock;isFree(Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean dungeontrain$freezeUntilFlipped(BlockState support, Operation<Boolean> original,
            @Local(argsOnly = true) ServerLevel level, @Local(argsOnly = true) BlockPos pos) {
        if (UpsideDownGravity.isFrozen(level, pos)) {
            UpsideDownGravity.recordFrozen(pos);   // replayed at the mirrored position after the flip
            return false;
        }
        if (UpsideDownGravity.isReversedShipBlock(level, pos)) {
            // On a carriage `support` is still the cell below (ship voxels never take the branch above).
            boolean placed = UpsideDownFallUpCredit.isPending(pos, level.getGameTime());
            return UpsideDownGravity.shipBlockFalls(placed, original.call(support),
                original.call(level.getBlockState(pos.above())));
        }
        return original.call(support);
    }

    /** A reversed block just started to rise: credit the player who placed it ({@code what_goes_up}). */
    @WrapOperation(method = "tick",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/item/FallingBlockEntity;fall(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/entity/item/FallingBlockEntity;"))
    private FallingBlockEntity dungeontrain$creditFallUp(Level level, BlockPos pos, BlockState state,
            Operation<FallingBlockEntity> original, @Local(argsOnly = true) ServerLevel serverLevel) {
        FallingBlockEntity entity = original.call(level, pos, state);
        if (UpsideDownGravity.isReversedBlock(serverLevel, pos)
                || UpsideDownGravity.isReversedShipBlock(serverLevel, pos)) {
            UpsideDownFallUpCredit.onFellUp(serverLevel, pos);
        }
        return entity;
    }
}

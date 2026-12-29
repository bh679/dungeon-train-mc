package games.brennan.dungeontrain.mixin.bclib;

import games.brennan.dungeontrain.train.CarriageStampGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import org.betterx.bclib.furniture.block.BaseChair;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Keeps a chair whole while Dungeon Train is building the room it stands in.
 *
 * <p>A chair is two blocks tall, and {@code BaseChair.updateShape} turns either half to air on any
 * neighbour change while the other half is missing. A stamp lays the bottom half first, so a block laid
 * beside it before the top half (another chair, a slab) deleted the chair, and a tribute room then saved
 * without it. What a stamp lays is authoritative, as in {@code FastPaintingStampSurviveMixin}; outside
 * the {@link CarriageStampGuard} window the chair behaves as BCLib has it. Guarded by
 * {@code ThirdPartyMixinPlugin} ({@code compat/mixinguard/ThirdPartyMixinTargets}).</p>
 */
@Mixin(BaseChair.class)
public abstract class BclibChairStampSurviveMixin {

    @Inject(method = "updateShape", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$keepDuringStamp(BlockState state, Direction direction, BlockState neighbor,
                                              LevelAccessor level, BlockPos pos, BlockPos neighborPos,
                                              CallbackInfoReturnable<BlockState> cir) {
        if (CarriageStampGuard.isActive()) cir.setReturnValue(state);
    }
}

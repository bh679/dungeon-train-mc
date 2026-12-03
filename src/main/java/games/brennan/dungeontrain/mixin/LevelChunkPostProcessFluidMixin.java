package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.world.InertFluidSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Skips the fluid ticks that cannot change anything when a freshly generated chunk starts ticking.
 * See {@link InertFluidSource} for why those ticks are no-ops and what they cost. Every other
 * post-process step (non-inert fluid ticks, waterlogged-block shape updates) runs as vanilla.
 *
 * <p>{@code @WrapOperation}, not {@code @Redirect}, so it composes with any other mod that wraps the
 * same call instead of failing to load.</p>
 */
@Mixin(LevelChunk.class)
public abstract class LevelChunkPostProcessFluidMixin {

    @WrapOperation(
        method = "postProcessGeneration",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/material/FluidState;tick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)V"
        )
    )
    private void dungeontrain$skipInertFluidTick(FluidState fluid, Level level, BlockPos pos, Operation<Void> original) {
        if (InertFluidSource.enabled && InertFluidSource.isInert(level, pos, fluid)) {
            InertFluidSource.SKIPPED.incrementAndGet();
            return;
        }
        InertFluidSource.TICKED.incrementAndGet();
        original.call(fluid, level, pos);
    }
}

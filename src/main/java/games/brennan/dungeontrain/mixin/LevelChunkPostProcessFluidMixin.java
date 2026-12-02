package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.world.InertFluidSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Skips the fluid ticks that cannot change anything when a freshly generated chunk starts ticking.
 * See {@link InertFluidSource} for why those ticks are no-ops and what they cost. Every other
 * post-process step (non-inert fluid ticks, waterlogged-block shape updates) runs as vanilla.
 *
 * <p>Plain {@code @Redirect}, not MixinExtras: the unit-test harness applies mixins without it.</p>
 */
@Mixin(LevelChunk.class)
public abstract class LevelChunkPostProcessFluidMixin {

    @Redirect(
        method = "postProcessGeneration",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/material/FluidState;tick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)V"
        )
    )
    private void dungeontrain$skipInertFluidTick(FluidState fluid, Level level, BlockPos pos) {
        if (InertFluidSource.enabled && InertFluidSource.isInert(level, pos, fluid)) {
            InertFluidSource.SKIPPED.incrementAndGet();
            return;
        }
        InertFluidSource.TICKED.incrementAndGet();
        fluid.tick(level, pos);
    }
}

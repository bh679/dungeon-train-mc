package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.worldgen.NetherCoreWaterBarrier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Stops overworld water flowing into the real-Nether core ({@link NetherCoreWaterBarrier}): a lush cave the
 * core's caverns cut into keeps its lake, but the lake can't pour down the netherrack wall.
 *
 * <p>Sibling of {@link FlowingFluidChuncksMixin}: the same {@code HEAD}-cancellable hook on
 * {@link FlowingFluid#canSpreadTo}, cancel-only, so the fluid mixins compose in any order. Server-side,
 * overworld only, water only.</p>
 */
@Mixin(FlowingFluid.class)
public class FlowingFluidNetherCoreMixin {

    @Inject(
        method = "canSpreadTo(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/material/FluidState;Lnet/minecraft/world/level/material/Fluid;)Z",
        at = @At("HEAD"),
        cancellable = true
    )
    private void dungeontrain$blockWaterIntoNetherCore(
        BlockGetter level,
        BlockPos fromPos,
        BlockState fromBlockState,
        Direction direction,
        BlockPos toPos,
        BlockState toBlockState,
        FluidState toFluidState,
        Fluid fluid,
        CallbackInfoReturnable<Boolean> cir
    ) {
        if (fluid != Fluids.WATER && fluid != Fluids.FLOWING_WATER) return;
        if (!(level instanceof ServerLevel server)) return;
        if (!server.dimension().equals(Level.OVERWORLD)) return;
        if (NetherCoreWaterBarrier.blocksSpread(server, fromPos.getX(), fromPos.getZ(), toPos.getX(), toPos.getZ())) {
            cir.setReturnValue(false); // overworld water may not run into the Nether
        }
    }
}

package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import games.brennan.dungeontrain.worldgen.PaletteRaceRetry;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LightChunk;
import net.minecraft.world.level.lighting.LightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Keeps the light engine alive when it reads a block whose chunk section is being written on
 * another thread: the read is tried again instead of failing the light task (which crashes the
 * server). The why and the measurements are in {@link PaletteRaceRetry}.
 *
 * <p>{@code LightEngine#getState} is the one place sky and block light read a block's state, and
 * its only chunk read is the wrapped {@code LightChunk.getBlockState}. The normal path gains a try
 * block and nothing else. {@code require = 0}: a mod that replaces the light engine may leave
 * nothing to wrap, and then there is nothing to guard.</p>
 */
@Mixin(LightEngine.class)
public abstract class LightEngineStateRetryMixin {

    @WrapOperation(
            method = "getState",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/chunk/LightChunk;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"),
            require = 0)
    private BlockState dungeontrain$rereadHalfWrittenBlock(LightChunk chunk, BlockPos pos, Operation<BlockState> original) {
        try {
            return original.call(chunk, pos);
        } catch (RuntimeException first) {
            return PaletteRaceRetry.reread(() -> original.call(chunk, pos), first);
        }
    }
}

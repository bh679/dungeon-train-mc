package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.perf.ChunkPromotionLog;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Times the work a freshly generated chunk does when it starts ticking, for {@link ChunkPromotionLog}.
 * Pure observation, {@code require = 0}.
 */
@Mixin(LevelChunk.class)
public abstract class LevelChunkPostProcessTimingMixin {

    @Inject(method = "postProcessGeneration", at = @At("HEAD"), require = 0)
    private void dungeontrain$promotionStart(CallbackInfo ci) {
        ChunkPromotionLog.begin();
    }

    @Inject(method = "postProcessGeneration", at = @At("RETURN"), require = 0)
    private void dungeontrain$promotionEnd(CallbackInfo ci) {
        ChunkPromotionLog.end((LevelChunk) (Object) this);
    }

    @Inject(method = "postProcessGeneration", require = 0,
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/Block;updateFromNeighbourShapes(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private void dungeontrain$shapeUpdate(CallbackInfo ci) {
        ChunkPromotionLog.onShapeUpdate();
    }
}

package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import games.brennan.dungeontrain.world.PoiColumnPrefetch;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.util.thread.BlockableEventLoop;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * A chunk coming off disk brings its POI column with it, read on the IO thread at the same time,
 * so the server-thread half of the load ({@code ChunkSerializer.read ->
 * PoiManager.checkConsistencyWithBlocks}) finds it in memory. In 1.21.1 that call joined the POI
 * file read on the server thread: 11 stall dumps of 0.75 s and more in the Dec 2026 lag sweep.
 * Vanilla does the same from 1.21.2 on.
 *
 * <p>Also the door {@link PoiColumnPrefetch#request(net.minecraft.server.level.ServerLevel, ChunkPos)}
 * comes in through, because the executor a prefetch must finish on is private here.</p>
 *
 * <p>{@code scheduleChunkLoad} can run on a worldgen thread, so nothing here looks at what is
 * loaded. A prefetch that fails or times out completes normally and the chunk loads as it always
 * did.</p>
 */
@Mixin(ChunkMap.class)
public abstract class ChunkMapPoiPrefetchMixin implements PoiColumnPrefetch.Host {

    @Shadow
    @Final
    private PoiManager poiManager;

    @Shadow
    @Final
    private BlockableEventLoop<Runnable> mainThreadExecutor;

    @Override
    public CompletableFuture<?> dungeontrain$prefetchPoi(ChunkPos pos) {
        return PoiColumnPrefetch.request(this.poiManager, this.mainThreadExecutor,
            this.mainThreadExecutor.isSameThread(), pos);
    }

    @WrapOperation(
        method = "scheduleChunkLoad",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ChunkMap;readChunk(Lnet/minecraft/world/level/ChunkPos;)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<Optional<CompoundTag>> dungeontrain$readChunkWithPoi(
            ChunkMap self, ChunkPos chunkPos, Operation<CompletableFuture<Optional<CompoundTag>>> original) {
        CompletableFuture<Optional<CompoundTag>> chunk = original.call(self, chunkPos);
        CompletableFuture<?> poi = PoiColumnPrefetch.request(this.poiManager, this.mainThreadExecutor, false, chunkPos);
        return chunk.thenCombine(poi, (tag, ignored) -> tag);
    }
}

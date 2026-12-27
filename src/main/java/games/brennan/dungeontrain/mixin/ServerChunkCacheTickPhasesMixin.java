package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.perf.TickPhaseClock;
import games.brennan.dungeontrain.perf.TickPhaseClock.ChunkPart;
import games.brennan.dungeontrain.perf.TickPhaseClock.Phase;
import net.minecraft.server.level.ServerChunkCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Splits the level tick's chunk phase for {@link TickPhaseClock}: ticket upkeep (up to the
 * {@code chunks} label), chunk ticking (mob spawning, random ticks, broadcasts, entity tracking) and unloading (from
 * the {@code unload} label). {@code ServerChunkCache.tick} also runs outside the level tick (saves,
 * spawn preparation); {@link TickPhaseClock#markChunk} ignores those calls.
 *
 * <p>Chunk ticking is split again into {@link ChunkPart}s. Spawning and random ticks alternate chunk
 * by chunk inside one profiler label, so those two are marked at their calls.</p>
 *
 * <p>Pure observation, {@code require = 0}; targets bytecode-verified against NeoForge 21.1.230.</p>
 */
@Mixin(ServerChunkCache.class)
public abstract class ServerChunkCacheTickPhasesMixin {

    @Inject(method = "tick", require = 0,
        at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V", args = "ldc=chunks"))
    private void dungeonTrain$phaseChunkTick(CallbackInfo ci) {
        TickPhaseClock.markChunk(Phase.CHUNK_TICK);
    }

    @Inject(method = "tick", require = 0,
        at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V", args = "ldc=unload"))
    private void dungeonTrain$phaseChunkUnload(CallbackInfo ci) {
        TickPhaseClock.markChunk(Phase.CHUNK_UNLOAD);
    }

    @Inject(method = "tickChunks", require = 0,
        at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiling/ProfilerFiller;push(Ljava/lang/String;)V", args = "ldc=filteringLoadedChunks"))
    private void dungeonTrain$partFilter(CallbackInfo ci) {
        TickPhaseClock.markChunkPart(ChunkPart.FILTER);
    }

    @Inject(method = "tickChunks", require = 0,
        at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V", args = "ldc=naturalSpawnCount"))
    private void dungeonTrain$partCount(CallbackInfo ci) {
        TickPhaseClock.markChunkPart(ChunkPart.COUNT);
    }

    @Inject(method = "tickChunks", require = 0,
        at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V", args = "ldc=spawnAndTick"))
    private void dungeonTrain$partLoop(CallbackInfo ci) {
        TickPhaseClock.markChunkPart(ChunkPart.REST);
    }

    @Inject(method = "tickChunks", require = 0,
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/NaturalSpawner;spawnForChunk(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/LevelChunk;Lnet/minecraft/world/level/NaturalSpawner$SpawnState;ZZZ)V"))
    private void dungeonTrain$partSpawn(CallbackInfo ci) {
        TickPhaseClock.markChunkPart(ChunkPart.SPAWN);
    }

    @Inject(method = "tickChunks", require = 0,
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/NaturalSpawner;spawnForChunk(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/LevelChunk;Lnet/minecraft/world/level/NaturalSpawner$SpawnState;ZZZ)V", shift = At.Shift.AFTER))
    private void dungeonTrain$partAfterSpawn(CallbackInfo ci) {
        TickPhaseClock.markChunkPart(ChunkPart.REST);
    }

    @Inject(method = "tickChunks", require = 0,
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;tickChunk(Lnet/minecraft/world/level/chunk/LevelChunk;I)V"))
    private void dungeonTrain$partBlocks(CallbackInfo ci) {
        TickPhaseClock.markChunkPart(ChunkPart.BLOCKS);
    }

    @Inject(method = "tickChunks", require = 0,
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;tickChunk(Lnet/minecraft/world/level/chunk/LevelChunk;I)V", shift = At.Shift.AFTER))
    private void dungeonTrain$partAfterBlocks(CallbackInfo ci) {
        TickPhaseClock.markChunkPart(ChunkPart.REST);
    }

    @Inject(method = "tickChunks", require = 0,
        at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V", args = "ldc=customSpawners"))
    private void dungeonTrain$partCustom(CallbackInfo ci) {
        TickPhaseClock.markChunkPart(ChunkPart.CUSTOM);
    }

    @Inject(method = "tickChunks", require = 0,
        at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V", args = "ldc=broadcast"))
    private void dungeonTrain$partBroadcast(CallbackInfo ci) {
        TickPhaseClock.markChunkPart(ChunkPart.BROADCAST);
    }

    @Inject(method = "tick", require = 0,
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ChunkMap;tick()V"))
    private void dungeonTrain$partTrack(CallbackInfo ci) {
        TickPhaseClock.markChunkPart(ChunkPart.TRACK);
    }
}

package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.perf.TickPhaseClock;
import games.brennan.dungeontrain.perf.TickPhaseClock.Phase;
import net.minecraft.server.level.ServerChunkCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Splits the level tick's chunk phase for {@link TickPhaseClock}: ticket upkeep (up to the
 * {@code chunks} label), chunk ticking (mob spawning, random ticks, broadcasts) and unloading (from
 * the {@code unload} label). {@code ServerChunkCache.tick} also runs outside the level tick (saves,
 * spawn preparation); {@link TickPhaseClock#markChunk} ignores those calls.
 *
 * <p>Pure observation, {@code require = 0}; targets bytecode-verified against NeoForge 21.1.228.</p>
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
}

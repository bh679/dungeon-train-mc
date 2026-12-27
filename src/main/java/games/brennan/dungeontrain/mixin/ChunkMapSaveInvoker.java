package games.brennan.dungeontrain.mixin;

import it.unimi.dsi.fastutil.longs.Long2LongMap;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Exposes {@code ChunkMap#saveChunkIfNeeded} (private): vanilla's own periodic chunk save, with its
 * readiness checks and 10 s per-chunk cooldown, and that cooldown map, so {@code world/ChunkSavePacer} can
 * pass over a chunk still cooling down without calling the save at all. The pacer saves exactly what
 * vanilla's incremental saver would, only on ticks vanilla's saver has no time left for.
 */
@Mixin(ChunkMap.class)
public interface ChunkMapSaveInvoker {

    @Invoker("saveChunkIfNeeded")
    boolean dungeontrain$saveChunkIfNeeded(ChunkHolder holder);

    /** Vanilla's save of one chunk, now: no cooldown. Only queues the write ({@code world/WorldStorageSave}). */
    @Invoker("save")
    boolean dungeontrain$save(ChunkAccess chunk);

    @Accessor("chunkSaveCooldowns")
    Long2LongMap dungeontrain$chunkSaveCooldowns();
}

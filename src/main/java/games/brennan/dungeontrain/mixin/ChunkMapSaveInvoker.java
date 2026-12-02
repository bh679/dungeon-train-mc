package games.brennan.dungeontrain.mixin;

import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Exposes {@code ChunkMap#saveChunkIfNeeded} (private): vanilla's own periodic chunk save, with its
 * readiness checks and 10 s per-chunk cooldown. {@code world/ChunkSavePacer} calls it so it saves exactly
 * what vanilla's incremental saver would, only on ticks vanilla's saver has no time left for.
 */
@Mixin(ChunkMap.class)
public interface ChunkMapSaveInvoker {

    @Invoker("saveChunkIfNeeded")
    boolean dungeontrain$saveChunkIfNeeded(ChunkHolder holder);
}

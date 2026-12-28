package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.Holder;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Builds at most one stand-in empty chunk per path search instead of one per block lookup.
 *
 * <p><b>Why:</b> {@code PathNavigationRegion.getChunk(int, int)} answers every lookup in an unloaded
 * or out-of-range chunk with a brand-new {@link EmptyLevelChunk}, sections and heightmaps included.
 * Carriages live in Sable plot space, where most neighbouring chunks are unloaded, so a single slow
 * search on the train did that about 11,700 times (207 MB allocated, 27 ms of CPU).</p>
 *
 * <p>The shared chunk keeps the position it was first built for. That is safe because the region only
 * reads block states, fluid states and block entities from it, and an empty chunk answers those the
 * same way at every position. It lives on the region, so it goes away with the search.</p>
 */
@Mixin(PathNavigationRegion.class)
public abstract class PathNavigationRegionEmptyChunkMixin {

    /** Built on the first lookup that misses; null when the search never leaves loaded chunks. */
    @Unique
    private EmptyLevelChunk dungeontrain$emptyChunk;

    /** {@code require = 2}: both misses, an unloaded chunk and one outside the region. */
    @WrapOperation(
            method = "getChunk(II)Lnet/minecraft/world/level/chunk/ChunkAccess;",
            at = @At(
                    value = "NEW",
                    target = "(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/core/Holder;)Lnet/minecraft/world/level/chunk/EmptyLevelChunk;"
            ),
            require = 2
    )
    private EmptyLevelChunk dungeontrain$reuseEmptyChunk(final Level level, final ChunkPos pos, final Holder<Biome> biome,
                                                         final Operation<EmptyLevelChunk> original) {
        if (this.dungeontrain$emptyChunk == null) {
            this.dungeontrain$emptyChunk = original.call(level, pos, biome);
        }
        return this.dungeontrain$emptyChunk;
    }
}

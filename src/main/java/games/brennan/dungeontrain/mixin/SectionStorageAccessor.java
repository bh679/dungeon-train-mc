package games.brennan.dungeontrain.mixin;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.storage.SectionStorage;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Reaches the private halves of vanilla's column read, so
 * {@link games.brennan.dungeontrain.world.PoiColumnPrefetch} can start the file read on the IO
 * thread and install the result later without the server thread waiting on it.
 *
 * <p>{@code tryRead} only talks to the IO worker and is safe from any thread. {@code storage} and
 * the three-argument {@code readColumn} belong to the server thread.</p>
 */
@Mixin(SectionStorage.class)
public interface SectionStorageAccessor {

    @Accessor("storage")
    Long2ObjectMap<?> dungeontrain$storage();

    @Accessor("registryAccess")
    RegistryAccess dungeontrain$registryAccess();

    @Accessor("levelHeightAccessor")
    LevelHeightAccessor dungeontrain$levelHeightAccessor();

    @Invoker("tryRead")
    CompletableFuture<Optional<CompoundTag>> dungeontrain$tryRead(ChunkPos chunkPos);

    @Invoker("readColumn")
    void dungeontrain$readColumn(ChunkPos chunkPos, RegistryOps<Tag> ops, @Nullable CompoundTag tag);
}

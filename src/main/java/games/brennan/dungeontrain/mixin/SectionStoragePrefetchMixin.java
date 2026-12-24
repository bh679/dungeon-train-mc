package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import games.brennan.dungeontrain.perf.PoiColdReads;
import games.brennan.dungeontrain.world.PoiColumnPrefetch;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.SectionStorage;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Vanilla's blocking column read ({@code readColumn(ChunkPos)}, which joins the file read on the
 * server thread) takes a read {@link PoiColumnPrefetch} already started instead of starting its
 * own. A finished read-ahead is used on the spot with no wait; one still in flight is waited on,
 * which is never longer than the read vanilla would have started now.
 *
 * <p>This is what makes the read-ahead hold while the server is behind: the other way a read-ahead
 * lands, a task on the chunk system's executor, is only run when a tick has time to spare.</p>
 *
 * <p>A read that still made the server thread wait is counted for the {@code [poi.cold]} debug
 * line.</p>
 */
@Mixin(SectionStorage.class)
public abstract class SectionStoragePrefetchMixin implements PoiColumnPrefetch.Store {

    @Shadow
    @Final
    private RegistryAccess registryAccess;

    @Shadow
    private void readColumn(ChunkPos chunkPos, RegistryOps<Tag> ops, @Nullable CompoundTag tag) {
        throw new AssertionError();
    }

    /** Reads started ahead of time and not yet installed, by {@code ChunkPos.toLong()}. Any thread. */
    @Unique
    private final ConcurrentHashMap<Long, CompletableFuture<Optional<CompoundTag>>> dungeontrain$pendingPoi =
        new ConcurrentHashMap<>();

    @Override
    public ConcurrentHashMap<Long, CompletableFuture<Optional<CompoundTag>>> dungeontrain$pendingPoi() {
        return this.dungeontrain$pendingPoi;
    }

    @WrapMethod(method = "readColumn(Lnet/minecraft/world/level/ChunkPos;)V")
    private void dungeontrain$useReadAhead(ChunkPos chunkPos, Operation<Void> original) {
        CompletableFuture<Optional<CompoundTag>> ahead = this.dungeontrain$pendingPoi.remove(chunkPos.toLong());
        if (ahead != null && ahead.isDone() && !ahead.isCompletedExceptionally()) {
            this.readColumn(chunkPos, this.registryAccess.createSerializationContext(NbtOps.INSTANCE),
                ahead.join().orElse(null));
            PoiColumnPrefetch.countUsed();
            return;
        }
        long start = System.nanoTime();
        try {
            Optional<CompoundTag> tag = ahead == null ? null : dungeontrain$await(ahead);
            if (tag == null) {
                original.call(chunkPos);
            } else {
                this.readColumn(chunkPos, this.registryAccess.createSerializationContext(NbtOps.INSTANCE),
                    tag.orElse(null));
            }
        } finally {
            PoiColdReads.record(chunkPos, System.nanoTime() - start);
        }
    }

    /**
     * A column about to be written makes any read-ahead of it out of date. NeoForge drops a
     * column from memory when its chunk unloads, right after this write; without this, a read-ahead
     * taken before the write could be handed back as the column when it is next wanted.
     */
    @Inject(method = "writeColumn(Lnet/minecraft/world/level/ChunkPos;)V", at = @At("HEAD"))
    private void dungeontrain$dropStaleReadAhead(ChunkPos chunkPos, CallbackInfo ci) {
        this.dungeontrain$pendingPoi.remove(chunkPos.toLong());
    }

    /** @return the read-ahead's answer, or null if it failed and vanilla should read for itself */
    @Unique
    @Nullable
    private static Optional<CompoundTag> dungeontrain$await(CompletableFuture<Optional<CompoundTag>> ahead) {
        try {
            return ahead.join();
        } catch (RuntimeException e) {
            return null;
        }
    }
}

package games.brennan.dungeontrain.world;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.mixin.SectionStorageAccessor;
import games.brennan.dungeontrain.util.ThrottledLog;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.level.ChunkPos;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Reads a chunk column's POI data (beds, job sites, portals) ahead of time, off the server thread.
 *
 * <p><b>Why:</b> in 1.21.1 the first touch of a column is {@code SectionStorage.readColumn}, which
 * joins the file read on the server thread. On a slow or busy disk that was a 0.75 to 3.5 s freeze
 * in player stall dumps: under a chunk load ({@code ChunkSerializer.read ->
 * checkConsistencyWithBlocks}), under a carriage stamp ({@code PoiManager.add}) and under a villager
 * job-site search over a carriage's plot ({@code PoiManager.getInChunk}). Minecraft 1.21.2 reads
 * the POI data next to the chunk; this is that behaviour for 1.21.1.</p>
 *
 * <p><b>How:</b> the file read starts at once on the IO worker and is kept, per storage, until the
 * column is wanted. The game's own blocking read ({@code SectionStoragePrefetchMixin}) then takes
 * that answer instead of reading again, so it holds even when the server is too far behind to run
 * queued tasks. As a tidy-up, a task on the chunk system's server-thread executor installs an
 * answer nothing has asked for, and only if the column is still absent, so it can never replace
 * data the game has since loaded or changed.</p>
 */
public final class PoiColumnPrefetch {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final CompletableFuture<?> DONE = CompletableFuture.completedFuture(null);
    /**
     * A prefetch that has not answered by now lets its chunk load go on without it; the game then
     * reads the column the old way. Only reachable if the IO worker stops answering (shutdown).
     */
    private static final long TIMEOUT_SECONDS = 5;
    private static final ThrottledLog FAILURE_LOG = new ThrottledLog(60_000);
    private static final AtomicLong INSTALLED = new AtomicLong();
    /**
     * A/B seam and support switch: {@code -Ddungeontrain.poiPrefetch=false} turns the read-ahead
     * off, and every column is read the vanilla way again.
     */
    private static final boolean ENABLED = !"false".equalsIgnoreCase(System.getProperty("dungeontrain.poiPrefetch"));

    private PoiColumnPrefetch() {}

    /** Implemented on {@code ChunkMap} by {@code ChunkMapPoiPrefetchMixin}. */
    public interface Host {
        CompletableFuture<?> dungeontrain$prefetchPoi(ChunkPos pos);
    }

    /** Server thread. Done when {@code pos}'s file has been read; at once if the column is in memory. */
    public static CompletableFuture<?> request(ServerLevel level, ChunkPos pos) {
        return ((Host) level.getChunkSource().chunkMap).dungeontrain$prefetchPoi(pos);
    }

    /** Implemented on {@code SectionStorage} by {@code SectionStoragePrefetchMixin}. */
    public interface Store {
        ConcurrentHashMap<Long, CompletableFuture<Optional<CompoundTag>>> dungeontrain$pendingPoi();
    }

    /**
     * Starts the read. Any thread. The returned future is done when the file has been read, not
     * when the column is installed: whoever touches the column next takes the answer from
     * {@link Store} without waiting.
     *
     * @param serverThread   the chunk system's server-thread executor
     * @param onServerThread whether the caller is on that thread, and so may look at what is loaded
     */
    public static CompletableFuture<?> request(PoiManager poi, Executor serverThread, boolean onServerThread,
                                               ChunkPos pos) {
        if (!ENABLED) return DONE;
        SectionStorageAccessor storage = (SectionStorageAccessor) (Object) poi;
        if (onServerThread && isLoaded(storage, pos)) return DONE;
        ConcurrentHashMap<Long, CompletableFuture<Optional<CompoundTag>>> pending =
            ((Store) (Object) poi).dungeontrain$pendingPoi();
        Long key = pos.toLong();
        CompletableFuture<Optional<CompoundTag>> known = pending.get(key);
        if (known != null) return lenient(known);
        CompletableFuture<Optional<CompoundTag>> read;
        try {
            read = storage.dungeontrain$tryRead(pos);
        } catch (RuntimeException e) {
            logFailure(pos, e);
            return DONE;
        }
        CompletableFuture<Optional<CompoundTag>> raced = pending.putIfAbsent(key, read);
        if (raced != null) return lenient(raced);
        // Tidy-up path: installs the answer if nothing has asked for the column by the time the
        // chunk system next runs its tasks, so an untouched read-ahead does not sit in the map.
        read.whenCompleteAsync((tag, error) -> {
            if (!pending.remove(key, read)) return;
            if (error != null) {
                logFailure(pos, error);
            } else {
                install(storage, pos, tag.orElse(null));
            }
        }, serverThread);
        return lenient(read);
    }

    /** A view of a read that never fails and never keeps a chunk load waiting past the timeout. */
    private static CompletableFuture<?> lenient(CompletableFuture<Optional<CompoundTag>> read) {
        if (read.isDone() && !read.isCompletedExceptionally()) return read;
        return read.exceptionally(error -> Optional.empty())
            .completeOnTimeout(Optional.empty(), TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    /** The game took a finished read-ahead instead of reading the column itself. */
    public static void countUsed() {
        INSTALLED.incrementAndGet();
    }

    /** Columns read ahead and put to use since the last call. */
    public static long drainInstalled() {
        return INSTALLED.getAndSet(0);
    }

    /** Server thread. A column is installed whole, so its lowest section stands for all of it. */
    private static boolean isLoaded(SectionStorageAccessor storage, ChunkPos pos) {
        int minSection = storage.dungeontrain$levelHeightAccessor().getMinSection();
        return storage.dungeontrain$storage().get(SectionPos.asLong(pos.x, minSection, pos.z)) != null;
    }

    private static void install(SectionStorageAccessor storage, ChunkPos pos, @Nullable CompoundTag tag) {
        if (isLoaded(storage, pos)) return;
        storage.dungeontrain$readColumn(pos,
            storage.dungeontrain$registryAccess().createSerializationContext(NbtOps.INSTANCE), tag);
        INSTALLED.incrementAndGet();
    }

    private static void logFailure(ChunkPos pos, Throwable error) {
        FAILURE_LOG.record().ifPresent(count -> LOGGER.warn(
            "[DungeonTrain] POI read-ahead failed for chunk {} ({} in the last {}s); the game will read it itself",
            pos, count, FAILURE_LOG.intervalSeconds(), error));
    }
}

package games.brennan.dungeontrain.train;

import com.mojang.logging.LogUtils;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Loads landed contents snapshots off the server thread, for {@link ContentsEntitySnapshot#restore}.
 *
 * <p>{@link #load} answers at once with one of three states: {@link Result#ready ready} (the queued
 * snapshot, or a finished read), {@link Result#ABSENT absent}, or {@link Result#LOADING loading} (a
 * read has been started on this thread's own daemon thread, so it never waits behind slow writes).
 * The caller asks again next tick.</p>
 *
 * <p>Anything queued on {@link ContentsSnapshotWriter} for the file wins over a finished read, and a
 * write or delete queued for the file drops any read of it ({@link #forget}), so a stale read is never
 * handed out. A finished read nobody picks up within {@link #UNCLAIMED_MS} is dropped, so a player who
 * walks off doesn't leave snapshots on the heap.</p>
 */
final class ContentsSnapshotReader {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final long UNCLAIMED_MS = 30_000L;

    /** The answer to {@link #load}. {@code snapshot} is set only when {@code state} is READY. */
    record Result(State state, ContentsEntitySnapshot snapshot) {
        static final Result LOADING = new Result(State.LOADING, null);
        static final Result ABSENT = new Result(State.ABSENT, null);

        static Result ready(ContentsEntitySnapshot snapshot) {
            return new Result(State.READY, snapshot);
        }
    }

    enum State { READY, ABSENT, LOADING }

    /** One read of one file. Filled in by the reader thread; read by the server thread. */
    private static final class Load {
        private volatile boolean done;
        private volatile ContentsEntitySnapshot snapshot;
        private volatile long doneAtMs;
    }

    private static final Map<Path, Load> LOADS = new ConcurrentHashMap<>();

    private static final ExecutorService READER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "DungeonTrain-ContentsSnapshotReads");
        thread.setDaemon(true);
        return thread;
    });

    /** Runs before each file read, on the reader thread. Dev builds and tests use it to fake a slow disk. */
    private static volatile ContentsSnapshotWriter.DiskHook readHook = file -> {};

    private ContentsSnapshotReader() {}

    /** The snapshot for {@code file} if it is known now; otherwise starts (or keeps waiting on) a read. */
    static Result load(Path file) {
        evictUnclaimed(System.currentTimeMillis());
        ContentsSnapshotWriter.Queued queued = ContentsSnapshotWriter.pending(file);
        if (queued != null) {
            // Still on its way to (or from) the disk: the queue is the truth. Not copied: the caller
            // copies each tag it uses and never changes the snapshot.
            LOADS.remove(file);
            return queued.isDelete() ? Result.ABSENT : Result.ready(queued.snapshot());
        }
        Load existing = LOADS.get(file);
        if (existing == null) {
            Load load = new Load();
            if (LOADS.putIfAbsent(file, load) == null) READER.execute(() -> read(file, load));
            return Result.LOADING;
        }
        if (!existing.done) return Result.LOADING;
        LOADS.remove(file, existing);
        ContentsEntitySnapshot snapshot = existing.snapshot;
        return snapshot == null ? Result.ABSENT : Result.ready(snapshot);
    }

    /** Drop any read of {@code file}: a write or delete was just queued for it. */
    static void forget(Path file) {
        LOADS.remove(file);
    }

    /** Drop every read. The session is ending. */
    static void clear() {
        LOADS.clear();
    }

    static void setReadHook(ContentsSnapshotWriter.DiskHook hook) {
        readHook = hook == null ? file -> {} : hook;
    }

    /** Reads still held (started or finished, not yet claimed). For tests. */
    static int held() {
        return LOADS.size();
    }

    /** Tests only: the eviction pass, at {@code nowMs}. */
    static void evictUnclaimed(long nowMs) {
        LOADS.entrySet().removeIf(e -> e.getValue().done && nowMs - e.getValue().doneAtMs > UNCLAIMED_MS);
    }

    private static void read(Path file, Load load) {
        try {
            load.snapshot = readNow(file);
        } finally {
            load.doneAtMs = System.currentTimeMillis();
            load.done = true;
        }
    }

    /**
     * The snapshot on disk at {@code file}, or null when there is none. A file that can't be read is
     * unrecoverable: it is dropped (through the writer's queue) so the group stops asking for it.
     */
    static ContentsEntitySnapshot readNow(Path file) {
        try {
            readHook.beforeWrite(file);
            if (!Files.isRegularFile(file)) return null;
            CompoundTag tag = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
            return ContentsEntitySnapshot.fromNbt(tag);
        } catch (IOException | RuntimeException e) {
            // RuntimeException covers a truncated / hand-edited file that parses as NBT but not as
            // our schema.
            LOGGER.warn("[DungeonTrain] Failed to read contents-despawn snapshot {}: {} — discarding",
                file, e.toString());
            ContentsSnapshotWriter.deleteIfIdle(file);
            return null;
        }
    }
}

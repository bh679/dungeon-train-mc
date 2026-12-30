package games.brennan.dungeontrain.world;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.mixin.ChunkMapChunksInvoker;
import games.brennan.dungeontrain.mixin.ChunkMapSaveInvoker;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Writes dirty chunks a few at a time every tick, so the periodic autosave finds almost nothing left to do.
 *
 * <h2>Why</h2>
 * <p>Vanilla writes dirty chunks between autosaves only at the end of {@code ChunkMap.processUnloads}: up to
 * 20 a tick, and only while {@code MinecraftServer#haveTime} says the tick finished early. Riding the train,
 * ticks often run over (fresh terrain, DT's corridor and carriage building, Sable), so that saver writes
 * close to nothing. Every new chunk and every chunk DT edits stays dirty until the autosave, which then
 * serialises thousands in one tick: the 1.5 to 6.7 s autosave freezes in player lag reports
 * ({@link AutosaveStats} measures this).</p>
 *
 * <h2>What</h2>
 * <p>After each server tick it calls vanilla's own {@code saveChunkIfNeeded} on dirty chunks, whether or not
 * the tick had time left, until {@link #BUDGET_NANOS_PER_TICK} is spent, walking each level round-robin
 * ({@link PaceCursor}). Vanilla's readiness checks and 10 s per-chunk cooldown apply unchanged, and
 * "Smaller saves" ({@code ChunkMapUntouchedSaveSkipMixin}) judges these saves like any other. It only adds
 * writes, earlier: the autosave, the pause save, {@code /save-all} and Save and Quit are untouched, and a
 * crash finds chunks on disk that are newer, never older.</p>
 *
 * <p>Server thread only.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ChunkSavePacer {

    /** Time spent writing chunks per server tick, across all levels. About 2 to 4 chunks. */
    static final long BUDGET_NANOS_PER_TICK = 3_000_000L;

    /** Clean chunks passed over between clock reads, so a pass over clean chunks costs few clock calls. */
    static final int CLOCK_CHECK_EVERY = 32;

    /** Ticks between snapshots of a level's chunk keys once a pass is done: at most one per second. */
    static final int RENEW_EVERY_TICKS = 20;

    private static volatile boolean enabled = true;

    private static final Map<String, PaceCursor> CURSORS = new HashMap<>();

    private ChunkSavePacer() {}

    public static boolean isEnabled() {
        return enabled;
    }

    /** {@code /dungeontrain debug chunk-saves pacer on|off}, for measuring with and without it. */
    public static void setEnabled(boolean value) {
        enabled = value;
    }

    /** One level's chunks as {@link #pace} sees them. Level-free so the loop is unit-testable. */
    interface Chunks {
        /** The keys of every loaded chunk, for a new pass. */
        long[] snapshot();

        /** Whether a save of {@code key} could write it now: dirty, fully generated, not cooling down. */
        boolean wantsSave(long key);

        /** Saves {@code key} through vanilla's {@code saveChunkIfNeeded}; true if it was written. */
        boolean save(long key);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (!enabled || !server.isRunning()) return;
        long tick = server.getTickCount();
        long deadline = System.nanoTime() + BUDGET_NANOS_PER_TICK;
        List<ServerLevel> levels = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) {
            if (!level.noSave()) levels.add(level);
        }
        // A different level goes first each tick, so a backlog in one never starves the others.
        int n = levels.size();
        for (int i = 0; i < n; i++) {
            ServerLevel level = levels.get((int) ((tick + i) % n));
            PaceCursor cursor = CURSORS.computeIfAbsent(level.dimension().location().toString(), k -> new PaceCursor());
            if (pace(cursor, chunksOf(level), System::nanoTime, deadline, tick)) return;
        }
    }

    /**
     * Walks {@code cursor} saving the chunks that want it until {@code deadline}. The clock is read before
     * every save, so no save starts once the budget is spent, and every {@link #CLOCK_CHECK_EVERY} chunks
     * passed over. A finished pass takes a new snapshot at most every {@link #RENEW_EVERY_TICKS}.
     *
     * @return true once the budget is spent, false if this level has nothing more to do this tick
     */
    static boolean pace(PaceCursor cursor, Chunks chunks, LongSupplier clock, long deadline, long tick) {
        int sinceClock = 0;
        while (true) {
            if (!cursor.hasNext()) {
                if (tick - cursor.lastResetTick < RENEW_EVERY_TICKS) return false;
                cursor.reset(chunks.snapshot(), tick);
                if (!cursor.hasNext()) return false;
            }
            long key = cursor.peek();
            if (chunks.wantsSave(key)) {
                if (clock.getAsLong() >= deadline) return true;
                cursor.advance();
                chunks.save(key);
                sinceClock = 0;
            } else {
                cursor.advance();
                if (++sinceClock >= CLOCK_CHECK_EVERY) {
                    sinceClock = 0;
                    if (clock.getAsLong() >= deadline) return true;
                }
            }
        }
    }

    private static Chunks chunksOf(ServerLevel level) {
        ChunkMap map = level.getChunkSource().chunkMap;
        ChunkMapChunksInvoker holders = (ChunkMapChunksInvoker) map;
        ChunkMapSaveInvoker saver = (ChunkMapSaveInvoker) map;
        return new Chunks() {
            @Override
            public long[] snapshot() {
                return keysOf(holders);
            }

            @Override
            public boolean wantsSave(long key) {
                ChunkHolder holder = holders.dungeontrain$getVisibleChunkIfPresent(key);
                ChunkAccess chunk = holder == null ? null : holder.getLatestChunk();
                if (chunk == null || !chunk.isUnsaved() || !isPeriodicallySaved(chunk)) return false;
                // Vanilla's 10 s cooldown, also set by "Smaller saves" on a chunk it skipped.
                return saver.dungeontrain$chunkSaveCooldowns().getOrDefault(key, -1L) <= System.currentTimeMillis();
            }

            @Override
            public boolean save(long key) {
                ChunkHolder holder = holders.dungeontrain$getVisibleChunkIfPresent(key);
                if (holder == null || !saver.dungeontrain$saveChunkIfNeeded(holder)) return false;
                AutosaveStats.notePacerWrite(level);
                return true;
            }
        };
    }

    /**
     * Whether a periodic save can write {@code chunk}: vanilla's {@code saveChunkIfNeeded} writes only a
     * full {@link LevelChunk} or an {@link ImposterProtoChunk}. A chunk still generating stays dirty until
     * its unload save.
     */
    public static boolean isPeriodicallySaved(ChunkAccess chunk) {
        return chunk instanceof LevelChunk || chunk instanceof ImposterProtoChunk;
    }

    private static long[] keysOf(ChunkMapChunksInvoker chunks) {
        LongArrayList keys = new LongArrayList();
        for (ChunkHolder holder : chunks.dungeontrain$getChunks()) keys.add(holder.getPos().toLong());
        return keys.toLongArray();
    }

    @SubscribeEvent
    public static void onServerStarting(ServerStartingEvent event) {
        CURSORS.clear();
        AutosaveStats.reset();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        // The stop's own flush save already waited for it; this covers a stop that never reached that save.
        LevelDataWriter.shared().drain();
        PlayerFileWriter.shared().drainAll();
        CURSORS.clear();
        AutosaveStats.reset();
    }
}

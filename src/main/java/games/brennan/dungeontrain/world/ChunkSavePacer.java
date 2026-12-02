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

import java.util.HashMap;
import java.util.Map;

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

    /** Clean chunks skipped between clock reads, so a pass over clean chunks costs no clock calls each. */
    private static final int CLOCK_CHECK_EVERY = 32;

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

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (!enabled || !server.isRunning()) return;
        long deadline = System.nanoTime() + BUDGET_NANOS_PER_TICK;
        for (ServerLevel level : server.getAllLevels()) {
            if (level.noSave()) continue;
            if (!paceLevel(level, deadline)) return;
        }
    }

    /** Saves dirty chunks in {@code level} until {@code deadline}; false once the budget is spent. */
    private static boolean paceLevel(ServerLevel level, long deadline) {
        ChunkMap map = level.getChunkSource().chunkMap;
        ChunkMapChunksInvoker chunks = (ChunkMapChunksInvoker) map;
        ChunkMapSaveInvoker saver = (ChunkMapSaveInvoker) map;
        PaceCursor cursor = CURSORS.computeIfAbsent(level.dimension().location().toString(), k -> new PaceCursor());
        boolean renewed = false;
        int sinceClock = 0;
        while (true) {
            if (!cursor.hasNext()) {
                if (renewed) return true; // one full pass this tick: nothing more to find here
                cursor.reset(keysOf(chunks));
                renewed = true;
                if (!cursor.hasNext()) return true;
            }
            ChunkHolder holder = chunks.dungeontrain$getVisibleChunkIfPresent(cursor.next());
            ChunkAccess chunk = holder == null ? null : holder.getLatestChunk();
            if (chunk != null && chunk.isUnsaved() && isPeriodicallySaved(chunk)) {
                if (saver.dungeontrain$saveChunkIfNeeded(holder)) AutosaveStats.notePacerWrite(level);
                sinceClock = CLOCK_CHECK_EVERY; // a save attempt may have been slow: read the clock now
            }
            if (++sinceClock >= CLOCK_CHECK_EVERY) {
                sinceClock = 0;
                if (System.nanoTime() >= deadline) return false;
            }
        }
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
        CURSORS.clear();
        AutosaveStats.reset();
    }
}

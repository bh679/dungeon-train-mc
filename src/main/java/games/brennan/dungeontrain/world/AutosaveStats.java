package games.brennan.dungeontrain.world;

import games.brennan.dungeontrain.portal.PortalRoomSaveHold;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;

/**
 * What one periodic autosave cost, and why that many chunks were waiting for it.
 *
 * <p>Player lag reports (Dec 2026) caught the 5-minute autosave holding the server thread 1.5 to 6.7 s in
 * {@code ChunkMap.saveAllChunks}. Between autosaves, vanilla writes dirty chunks only at the end of
 * {@code ChunkMap.processUnloads}, at most 20 a tick and only while the tick has time left
 * ({@code MinecraftServer#haveTime}). A tick that runs over leaves them all for the autosave. So per
 * autosave, per level, this logs the dirty chunks it found and wrote, and since the previous autosave how
 * many chunks vanilla's own incremental saver and {@link ChunkSavePacer} wrote and how many ticks vanilla's
 * saver was starved of time. WARN from {@link #SLOW_AUTOSAVE_LOG_MS}, DEBUG otherwise, so a bug report's
 * {@code debug.log} carries every one.</p>
 *
 * <p>Server thread only: the counters are plain fields.</p>
 */
public final class AutosaveStats {

    private static final Logger LOGGER = LoggerFactory.getLogger("DungeonTrain/AutoSave");

    /**
     * An autosave (or one level's part of it) at least this long logs at WARN, so a release log shows the
     * freezes players feel and stays quiet otherwise; shorter ones go to {@code debug.log} only.
     */
    public static final long SLOW_AUTOSAVE_LOG_MS = 1_000;

    /** Counters for one level since its previous autosave. */
    static final class Window {
        long vanillaWritten;
        long pacerWritten;
        long ticks;
        long starvedTicks;
    }

    /** What the autosave found before it wrote anything. */
    record Dirty(int visible, int dirty, int touched, int portalHeld, int generating) {}

    /** The calls {@code ServerLevel.save} makes, timed by {@code ServerLevelAutosavePhasesMixin}. */
    public enum Phase { SAVED_DATA, CHUNK_CACHE, ENTITIES, SAVE_EVENT }

    /** Slowest SavedData files named per level line. */
    private static final int SAVED_DATA_SHOWN = 3;

    private static final Map<String, Window> WINDOWS = new HashMap<>();
    private static final long[] PHASE_NANOS = new long[Phase.values().length];
    private static final Map<String, Long> SAVED_DATA_NANOS = new HashMap<>();
    private static long levelSaveStartNanos;
    private static long lastChunkPassMs;
    private static boolean inAutosave;
    private static Dirty pending;
    private static long passStartNanos;
    /** This autosave's {@code level.dat} step on the server thread, or -1 before it runs. */
    private static long levelDataNanos = -1;
    private static boolean levelDataDeferred;

    // Totals since the server started, for /dungeontrain debug chunk-saves.
    private static long autosaves;
    private static long slowestMs;
    private static long lastMs;
    private static int lastDirty;
    private static long pacerTotal;
    private static long lastTotalMs;
    private static long slowestTotalMs;

    private AutosaveStats() {}

    private static Window window(ServerLevel level) {
        return WINDOWS.computeIfAbsent(level.dimension().location().toString(), k -> new Window());
    }

    /** The periodic autosave in {@code MinecraftServer.tickServer} begins ({@code true}) or ends. */
    public static void setInAutosave(boolean value) {
        if (value) {
            levelDataNanos = -1;
            AutosaveFileTimes.begin();
        }
        inAutosave = value;
    }

    public static boolean inAutosave() {
        return inAutosave;
    }

    /** The whole autosave (chunks, entities, Sable, level data, players) took {@code ms}. */
    public static void noteAutosave(long ms) {
        String line = formatTotal(ms, ChunkSavePacer.isEnabled(), levelDataNanos, levelDataDeferred,
            LevelDataWriter.shared().lastWriteMs());
        if (ms >= SLOW_AUTOSAVE_LOG_MS) {
            LOGGER.warn(line);
            LOGGER.warn(AutosaveFileTimes.line());
        } else {
            LOGGER.debug(line);
            LOGGER.debug(AutosaveFileTimes.line());
        }
        lastTotalMs = ms;
        slowestTotalMs = Math.max(slowestTotalMs, ms);
    }

    /**
     * The {@code level.dat} step of a save held the server thread for {@code nanos}. {@code deferred}:
     * the write itself went to {@link LevelDataWriter}, so that time is the tag copy alone.
     */
    public static void noteLevelData(long nanos, boolean deferred) {
        if (!inAutosave) return;
        levelDataNanos = nanos;
        levelDataDeferred = deferred;
    }

    /**
     * The whole-autosave line. {@code writerLastMs} is the previous background write (this autosave's is
     * still running when the line is logged), -1 if none has finished. Level-free so it is unit-testable.
     */
    static String formatTotal(long ms, boolean pacerOn, long levelDataNanos, boolean deferred, long writerLastMs) {
        String levelData = levelDataNanos < 0 ? "not written"
            : (levelDataNanos / 1_000_000L) + " ms on the server thread, "
                + (deferred ? "written off-thread (previous write " + (writerLastMs < 0 ? "none" : writerLastMs + " ms") + ")"
                            : "written in place");
        return "[DT-AutoSave] autosave took " + ms + " ms (pacer " + (pacerOn ? "on" : "off") + "); level.dat "
            + levelData;
    }

    /** One level's {@code ServerLevel.save} begins inside the autosave. */
    public static void beginLevelSave() {
        java.util.Arrays.fill(PHASE_NANOS, 0L);
        SAVED_DATA_NANOS.clear();
        lastChunkPassMs = 0;
        levelSaveStartNanos = System.nanoTime();
    }

    public static void addPhase(Phase phase, long nanos) {
        if (inAutosave) PHASE_NANOS[phase.ordinal()] += nanos;
    }

    /** One SavedData file ({@code name}) took {@code nanos} to serialise. */
    public static void noteSavedData(String name, long nanos) {
        SAVED_DATA_NANOS.merge(name, nanos, Long::sum);
    }

    /** One level's {@code ServerLevel.save} has ended: logs where its time went. */
    public static void endLevelSave(ServerLevel level) {
        long totalMs = (System.nanoTime() - levelSaveStartNanos) / 1_000_000L;
        String line = formatLevel(level.dimension().location().toString(), totalMs, phaseMs(), lastChunkPassMs,
            slowestSavedData(SAVED_DATA_NANOS, SAVED_DATA_SHOWN));
        if (totalMs >= SLOW_AUTOSAVE_LOG_MS) LOGGER.warn(line);
        else LOGGER.debug(line);
    }

    private static long[] phaseMs() {
        long[] ms = new long[PHASE_NANOS.length];
        for (int i = 0; i < ms.length; i++) ms[i] = PHASE_NANOS[i] / 1_000_000L;
        return ms;
    }

    /** The {@code count} slowest SavedData files, "name N ms" each. Level-free so it is unit-testable. */
    static String slowestSavedData(Map<String, Long> nanosByName, int count) {
        return nanosByName.entrySet().stream()
            .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
            .limit(count)
            .map(e -> e.getKey() + " " + (e.getValue() / 1_000_000L) + " ms")
            .collect(java.util.stream.Collectors.joining(", "));
    }

    /** One level's line. Level-free so it is unit-testable. */
    static String formatLevel(String dimension, long totalMs, long[] phaseMs, long chunkPassMs, String slowestData) {
        long sum = 0;
        for (long ms : phaseMs) sum += ms;
        long chunkCache = phaseMs[Phase.CHUNK_CACHE.ordinal()];
        return "[DT-AutoSave] " + dimension + " level save took " + totalMs + " ms: saved data "
            + phaseMs[Phase.SAVED_DATA.ordinal()] + " ms (" + (slowestData.isEmpty() ? "none dirty" : slowestData)
            + "), chunk cache " + chunkCache + " ms (chunks " + chunkPassMs + ", distance/other "
            + Math.max(0, chunkCache - chunkPassMs) + "), entities " + phaseMs[Phase.ENTITIES.ordinal()]
            + " ms, save event " + phaseMs[Phase.SAVE_EVENT.ordinal()] + " ms, other " + Math.max(0, totalMs - sum) + " ms";
    }

    /** One {@code processUnloads} pass: whether vanilla's incremental saver had time this tick. */
    public static void noteVanillaTick(ServerLevel level, boolean hadTime) {
        Window w = window(level);
        w.ticks++;
        if (!hadTime) w.starvedTicks++;
    }

    /** Vanilla's incremental saver wrote one chunk. */
    public static void noteVanillaWrite(ServerLevel level) {
        window(level).vanillaWritten++;
    }

    /** {@link ChunkSavePacer} wrote one chunk. */
    public static void notePacerWrite(ServerLevel level) {
        window(level).pacerWritten++;
        pacerTotal++;
    }

    /** The autosave's chunk pass for {@code level} starts: counts what is waiting. */
    public static void beginChunkPass(ServerLevel level, Iterable<ChunkHolder> holders) {
        int visible = 0, dirty = 0, touched = 0, held = 0, generating = 0;
        for (ChunkHolder holder : holders) {
            visible++;
            ChunkAccess chunk = holder.getLatestChunk();
            if (chunk == null || !chunk.isUnsaved()) continue;
            if (!ChunkSavePacer.isPeriodicallySaved(chunk)) {
                generating++; // still generating: only its unload save writes it
                continue;
            }
            dirty++;
            if (TouchedChunks.isTouched(level, chunk)) touched++;
            else if (PortalRoomSaveHold.isHeld(chunk.getPos().toLong())) held++;
        }
        pending = new Dirty(visible, dirty, touched, held, generating);
        passStartNanos = System.nanoTime();
    }

    /** The autosave's chunk pass for {@code level} has ended: logs it and starts a new window. */
    public static void endChunkPass(ServerLevel level, Iterable<ChunkHolder> holders) {
        if (pending == null) return;
        long ms = (System.nanoTime() - passStartNanos) / 1_000_000L;
        int stillDirty = 0;
        for (ChunkHolder holder : holders) {
            ChunkAccess chunk = holder.getLatestChunk();
            if (chunk != null && chunk.isUnsaved() && ChunkSavePacer.isPeriodicallySaved(chunk)) stillDirty++;
        }
        Window w = window(level);
        String line = format(level.dimension().location().toString(), ms, pending, stillDirty, w);
        if (ms >= SLOW_AUTOSAVE_LOG_MS) LOGGER.warn(line);
        else LOGGER.debug(line);
        autosaves++;
        lastMs = ms;
        lastChunkPassMs = ms;
        lastDirty = pending.dirty();
        slowestMs = Math.max(slowestMs, ms);
        WINDOWS.put(level.dimension().location().toString(), new Window());
        pending = null;
    }

    /** One autosave line. Level-free so it is unit-testable. */
    static String format(String dimension, long ms, Dirty dirty, int stillDirty, Window w) {
        int written = Math.max(0, dirty.dirty() - stillDirty);
        int other = dirty.dirty() - dirty.touched() - dirty.portalHeld();
        long starvedPct = w.ticks == 0 ? 0 : (w.starvedTicks * 100) / w.ticks;
        return "[DT-AutoSave] " + dimension + " chunks took " + ms + " ms: visible " + dirty.visible()
            + ", dirty " + dirty.dirty() + " (touched " + dirty.touched() + ", portal " + dirty.portalHeld()
            + ", other " + other + "), written " + written + ", left dirty " + stillDirty
            + ", still generating " + dirty.generating()
            + "; since last autosave: vanilla wrote " + w.vanillaWritten + ", pacer wrote " + w.pacerWritten
            + " (pacer " + (ChunkSavePacer.isEnabled() ? "on" : "off") + "), vanilla saver starved "
            + w.starvedTicks + "/" + w.ticks + " ticks (" + starvedPct + "%)";
    }

    /** One line for {@code /dungeontrain debug chunk-saves}. */
    public static String summary() {
        return "autosaves=" + autosaves + " total last=" + lastTotalMs + " ms slowest=" + slowestTotalMs
            + " ms; chunk pass last=" + lastMs + " ms (" + lastDirty + " dirty) slowest=" + slowestMs
            + " ms, pacer " + (ChunkSavePacer.isEnabled() ? "on" : "off") + " wrote " + pacerTotal + " chunks; "
            + LevelDataWriter.shared().summary();
    }

    /** A new server: nothing carries over. */
    public static void reset() {
        WINDOWS.clear();
        inAutosave = false;
        pending = null;
        autosaves = 0;
        slowestMs = 0;
        lastMs = 0;
        lastDirty = 0;
        pacerTotal = 0;
        lastTotalMs = 0;
        slowestTotalMs = 0;
        levelDataNanos = -1;
    }
}

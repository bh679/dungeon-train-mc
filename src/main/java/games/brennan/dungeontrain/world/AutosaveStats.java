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

    /** An autosave chunk pass at least this long logs at WARN. */
    public static final long SLOW_AUTOSAVE_LOG_MS = 250;

    /** Counters for one level since its previous autosave. */
    static final class Window {
        long vanillaWritten;
        long pacerWritten;
        long ticks;
        long starvedTicks;
    }

    /** What the autosave found before it wrote anything. */
    record Dirty(int visible, int dirty, int touched, int portalHeld, int generating) {}

    private static final Map<String, Window> WINDOWS = new HashMap<>();
    private static boolean inAutosave;
    private static Dirty pending;
    private static long passStartNanos;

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
        inAutosave = value;
    }

    public static boolean inAutosave() {
        return inAutosave;
    }

    /** The whole autosave (chunks, entities, Sable, level data, players) took {@code ms}. */
    public static void noteAutosave(long ms) {
        String line = "[DT-AutoSave] autosave took " + ms + " ms (pacer " + (ChunkSavePacer.isEnabled() ? "on" : "off") + ")";
        if (ms >= SLOW_AUTOSAVE_LOG_MS) LOGGER.warn(line);
        else LOGGER.info(line);
        lastTotalMs = ms;
        slowestTotalMs = Math.max(slowestTotalMs, ms);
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
            + " ms, pacer " + (ChunkSavePacer.isEnabled() ? "on" : "off") + " wrote " + pacerTotal + " chunks";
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
    }
}

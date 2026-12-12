package games.brennan.dungeontrain.world;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChunkSavePacingTest {

    /** A level of {@code count} chunks, keys 0..count-1; each save advances the clock by {@code saveNanos}. */
    private static final class FakeChunks implements ChunkSavePacer.Chunks {
        final long[] keys;
        final Set<Long> dirty = new HashSet<>();
        final List<Long> saved = new ArrayList<>();
        final AtomicLong clock;
        final long saveNanos;
        int snapshots;

        FakeChunks(int count, AtomicLong clock, long saveNanos) {
            keys = new long[count];
            for (int i = 0; i < count; i++) keys[i] = i;
            this.clock = clock;
            this.saveNanos = saveNanos;
        }

        @Override public long[] snapshot() { snapshots++; return keys.clone(); }
        @Override public boolean wantsSave(long key) { return dirty.contains(key); }
        @Override public boolean save(long key) {
            clock.addAndGet(saveNanos);
            saved.add(key);
            dirty.remove(key);
            return true;
        }
    }

    @Test
    void noSaveStartsOnceTheBudgetIsSpent() {
        AtomicLong clock = new AtomicLong();
        FakeChunks chunks = new FakeChunks(100, clock, 1_000_000L); // 1 ms a save
        for (long k = 0; k < 100; k++) chunks.dirty.add(k);
        PaceCursor cursor = new PaceCursor();
        boolean spent = ChunkSavePacer.pace(cursor, chunks, clock::get, 3_000_000L, 0);
        assertTrue(spent);
        assertEquals(List.of(0L, 1L, 2L), chunks.saved); // the 4th would start at the deadline
    }

    @Test
    void theNextTickCarriesOnWhereThisOneStopped() {
        AtomicLong clock = new AtomicLong();
        FakeChunks chunks = new FakeChunks(10, clock, 1_000_000L);
        for (long k = 0; k < 10; k++) chunks.dirty.add(k);
        PaceCursor cursor = new PaceCursor();
        ChunkSavePacer.pace(cursor, chunks, clock::get, clock.get() + 2_000_000L, 0);
        ChunkSavePacer.pace(cursor, chunks, clock::get, clock.get() + 2_000_000L, 1);
        assertEquals(List.of(0L, 1L, 2L, 3L), chunks.saved);
        assertEquals(1, chunks.snapshots);
    }

    @Test
    void cleanChunksAreNeverSaved() {
        AtomicLong clock = new AtomicLong();
        FakeChunks chunks = new FakeChunks(50, clock, 1_000_000L);
        chunks.dirty.add(7L);
        chunks.dirty.add(40L);
        boolean spent = ChunkSavePacer.pace(new PaceCursor(), chunks, clock::get, 3_000_000L, 0);
        assertFalse(spent);
        assertEquals(List.of(7L, 40L), chunks.saved);
    }

    @Test
    void aFinishedPassWaitsBeforeTheNextSnapshot() {
        AtomicLong clock = new AtomicLong();
        FakeChunks chunks = new FakeChunks(5, clock, 1L);
        PaceCursor cursor = new PaceCursor();
        for (long tick = 0; tick < ChunkSavePacer.RENEW_EVERY_TICKS * 3; tick++) {
            ChunkSavePacer.pace(cursor, chunks, clock::get, Long.MAX_VALUE, tick);
        }
        assertEquals(3, chunks.snapshots); // one per second, not one per tick
        chunks.dirty.add(2L);
        ChunkSavePacer.pace(cursor, chunks, clock::get, Long.MAX_VALUE, ChunkSavePacer.RENEW_EVERY_TICKS * 3L);
        assertEquals(List.of(2L), chunks.saved);
    }

    @Test
    void cursorCarriesOnWhereItStopped() {
        PaceCursor cursor = new PaceCursor();
        assertFalse(cursor.hasNext());
        cursor.reset(new long[] {1, 2, 3}, 0);
        assertEquals(1, cursor.next());
        assertEquals(2, cursor.peek());
        cursor.advance();
        assertEquals(1, cursor.remaining());
        assertEquals(3, cursor.next());
        assertFalse(cursor.hasNext());
    }

    @Test
    void autosaveLineSplitsWhyChunksWereDirty() {
        AutosaveStats.Window w = new AutosaveStats.Window();
        w.vanillaWritten = 12;
        w.pacerWritten = 900;
        w.ticks = 6000;
        w.starvedTicks = 4500;
        String line = AutosaveStats.format("minecraft:overworld", 42,
            new AutosaveStats.Dirty(3800, 120, 5, 2, 300), 20, w);
        assertTrue(line.startsWith("[DT-AutoSave] minecraft:overworld chunks took 42 ms"), line);
        assertTrue(line.contains("dirty 120 (touched 5, portal 2, other 113), written 100, left dirty 20, still generating 300"), line);
        assertTrue(line.contains("vanilla wrote 12, pacer wrote 900"), line);
        assertTrue(line.contains("starved 4500/6000 ticks (75%)"), line);
    }

    @Test
    void totalLineSaysWhereLevelDatWasWritten() {
        assertEquals("[DT-AutoSave] autosave took 180 ms (pacer on); level.dat 2 ms on the server thread, "
                + "written off-thread (previous write 3400 ms)",
            AutosaveStats.formatTotal(180, true, 2_400_000L, true, 3400));
        assertEquals("[DT-AutoSave] autosave took 180 ms (pacer on); level.dat 0 ms on the server thread, "
                + "written off-thread (previous write none)",
            AutosaveStats.formatTotal(180, true, 400_000L, true, -1));
        assertEquals("[DT-AutoSave] autosave took 3600 ms (pacer off); level.dat 3400 ms on the server thread, "
                + "written in place",
            AutosaveStats.formatTotal(3600, false, 3_400_000_000L, false, -1));
        assertEquals("[DT-AutoSave] autosave took 5 ms (pacer on); level.dat not written",
            AutosaveStats.formatTotal(5, true, -1, false, -1));
    }

    @Test
    void levelLineNamesWhereTheTimeWent() {
        Map<String, Long> data = new HashMap<>();
        data.put("a.dat", 5_000_000L);
        data.put("b.dat", 90_000_000L);
        data.put("c.dat", 1_000_000L);
        data.put("d.dat", 20_000_000L);
        String slowest = AutosaveStats.slowestSavedData(data, 3);
        assertEquals("b.dat 90 ms, d.dat 20 ms, a.dat 5 ms", slowest);
        String line = AutosaveStats.formatLevel("minecraft:overworld", 1700, new long[] {116, 1300, 20, 4}, 834, slowest);
        assertTrue(line.contains("saved data 116 ms (b.dat 90 ms"), line);
        assertTrue(line.contains("chunk cache 1300 ms (chunks 834, distance/other 466)"), line);
        assertTrue(line.endsWith("other 260 ms"), line);
    }
}

package games.brennan.dungeontrain.world;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChunkSavePacingTest {

    @Test
    void cursorCarriesOnWhereItStopped() {
        PaceCursor cursor = new PaceCursor();
        assertFalse(cursor.hasNext());
        cursor.reset(new long[] {1, 2, 3});
        assertEquals(1, cursor.next());
        // the next tick resumes at 2, not back at the front
        assertEquals(2, cursor.next());
        assertEquals(1, cursor.remaining());
        assertEquals(3, cursor.next());
        assertFalse(cursor.hasNext());
        cursor.reset(new long[] {7});
        assertTrue(cursor.hasNext());
        assertEquals(7, cursor.next());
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
    void budgetIsAFewMilliseconds() {
        assertTrue(ChunkSavePacer.BUDGET_NANOS_PER_TICK <= 5_000_000L);
        assertTrue(AutosaveStats.SLOW_AUTOSAVE_LOG_MS <= 250);
    }
}

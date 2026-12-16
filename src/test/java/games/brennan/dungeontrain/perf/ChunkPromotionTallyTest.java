package games.brennan.dungeontrain.perf;

import games.brennan.dungeontrain.perf.ChunkPromotionTally.Totals;
import games.brennan.dungeontrain.perf.ChunkPromotionTally.Work;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChunkPromotionTallyTest {

    private static final String DIM = "minecraft:overworld";

    private static long ms(long ms) {
        return ms * 1_000_000L;
    }

    private static void chunk(ChunkPromotionTally tally, long fromMs, long toMs, long pos) {
        tally.begin(ms(fromMs), Work.NONE);
        tally.end(ms(toMs), Work.NONE, pos, DIM);
    }

    @Test
    @DisplayName("a loop of quick chunks writes nothing")
    void quickChunks_areNotSlow() {
        ChunkPromotionTally tally = new ChunkPromotionTally();
        for (int i = 0; i < 10; i++) chunk(tally, i * 10, i * 10 + 2, i);
        Totals totals = tally.takeLoop();
        assertEquals(10, totals.chunks());
        assertEquals(ms(20), totals.nanos());
        assertFalse(totals.isSlow());
    }

    @Test
    @DisplayName("one chunk at 100 ms is slow, and is named")
    void oneSlowChunk() {
        ChunkPromotionTally tally = new ChunkPromotionTally();
        chunk(tally, 0, 2, 1);
        chunk(tally, 10, 110, 42);
        chunk(tally, 120, 122, 3);
        Totals totals = tally.takeLoop();
        assertTrue(totals.isSlow());
        assertEquals(42, totals.worstChunk());
        assertEquals(ms(100), totals.worstNanos());
    }

    @Test
    @DisplayName("many quick chunks adding up to 250 ms are slow")
    void manyChunksTogether() {
        ChunkPromotionTally tally = new ChunkPromotionTally();
        for (int i = 0; i < 25; i++) chunk(tally, i * 10, i * 10 + 10, i);
        assertTrue(tally.takeLoop().isSlow());
        assertFalse(tally.takeLoop().isSlow(), "the next loop starts from zero");
    }

    @Test
    @DisplayName("a chunk started inside another is counted, but its time only once")
    void nestedChunk() {
        ChunkPromotionTally tally = new ChunkPromotionTally();
        tally.begin(0, Work.NONE);
        tally.begin(ms(10), new Work(5, 0, 0));
        tally.end(ms(60), new Work(9, 1, 0), 2, DIM);
        tally.end(ms(80), new Work(10, 1, 3), 1, DIM);
        Totals totals = tally.takeLoop();
        assertEquals(2, totals.chunks());
        assertEquals(1, totals.nested());
        assertEquals(ms(80), totals.nanos());
        assertEquals(1, totals.worstChunk());
        assertEquals(new Work(10, 1, 3), totals.work());
    }

    @Test
    @DisplayName("work is the difference from when the chunk began")
    void workIsADelta() {
        ChunkPromotionTally tally = new ChunkPromotionTally();
        tally.begin(0, new Work(100, 200, 300));
        tally.end(ms(1), new Work(101, 220, 303), 1, DIM);
        assertEquals(new Work(1, 20, 3), tally.takeLoop().worstWork());
    }

    @Test
    @DisplayName("a chunk that threw does not swallow the chunks of later loops")
    void abandonedChunk_isCleared() {
        ChunkPromotionTally tally = new ChunkPromotionTally();
        tally.begin(0, Work.NONE);
        tally.takeLoop();
        chunk(tally, 10, 120, 8);
        Totals totals = tally.takeLoop();
        assertEquals(1, totals.chunks());
        assertEquals(0, totals.nested());
        assertEquals(8, totals.worstChunk());
    }

    @Test
    @DisplayName("the line carries every field")
    void format() {
        Totals totals = new Totals(3, 1, ms(300), new Work(4, 5000, 6),
            ms(150), ChunkPos.asLong(520, -3), DIM, new Work(1, 2000, 2));
        assertEquals("[DT-ChunkPromotion] chunks=3 nested=1 totalMs=300.0 fluidTicked=4 fluidSkipped=5000 shapeUpdates=6"
            + " worstMs=150.0 worstChunk=520,-3 worstDim=minecraft:overworld worstFluidTicked=1 worstFluidSkipped=2000"
            + " worstShapeUpdates=2 paused=true", ChunkPromotionLog.format(totals, true));
    }
}

package games.brennan.dungeontrain.editor;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The rules of a deferred dirty scan ({@link EditorDirtyScanWait}) and the chunks it waits for. */
final class EditorDirtyScanWaitTest {

    @Test
    @DisplayName("idle until somebody joins, idle again after reset")
    void waitingFollowsWaiters() {
        EditorDirtyScanWait wait = new EditorDirtyScanWait();
        assertFalse(wait.isWaiting());
        wait.join(UUID.randomUUID());
        assertTrue(wait.isWaiting());
        wait.reset();
        assertFalse(wait.isWaiting());
        assertTrue(wait.ticketed().isEmpty());
        assertEquals(0, wait.waitedTicks());
    }

    @Test
    @DisplayName("a player who asks twice, and a second player, share one scan")
    void requestsJoinThePendingScan() {
        EditorDirtyScanWait wait = new EditorDirtyScanWait();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        wait.join(a);
        wait.join(a);
        wait.join(b);
        assertEquals(Set.of(a, b), wait.waiters());
    }

    @Test
    @DisplayName("a chunk is ticketed once, however many ticks report it missing")
    void ticketsOnlyNewChunks() {
        EditorDirtyScanWait wait = new EditorDirtyScanWait();
        assertEquals(Set.of(1L, 2L), wait.ticket(Set.of(1L, 2L)));
        assertEquals(Set.of(3L), wait.ticket(Set.of(2L, 3L)));
        assertTrue(wait.ticket(Set.of(1L, 3L)).isEmpty());
        assertEquals(Set.of(1L, 2L, 3L), wait.ticketed());
    }

    @Test
    @DisplayName("scans on the tick everything is loaded")
    void scansWhenLoaded() {
        EditorDirtyScanWait wait = new EditorDirtyScanWait();
        assertEquals(EditorDirtyScanWait.Step.WAIT, wait.tick(5));
        assertEquals(EditorDirtyScanWait.Step.SCAN, wait.tick(0));
    }

    @Test
    @DisplayName("gives up when no chunk has arrived for a while, and scans anyway")
    void timesOutWithoutProgress() {
        EditorDirtyScanWait wait = new EditorDirtyScanWait();
        assertEquals(EditorDirtyScanWait.Step.WAIT, wait.tick(9)); // first sight of 9 counts as progress
        for (int i = 1; i < EditorDirtyScanWait.NO_PROGRESS_TICKS; i++) {
            assertEquals(EditorDirtyScanWait.Step.WAIT, wait.tick(9), "stalled tick " + i);
        }
        assertEquals(EditorDirtyScanWait.Step.SCAN_TIMED_OUT, wait.tick(9));
    }

    @Test
    @DisplayName("keeps waiting past that while chunks keep arriving")
    void progressExtendsTheWait() {
        EditorDirtyScanWait wait = new EditorDirtyScanWait();
        int missing = 1000;
        for (int i = 0; i < EditorDirtyScanWait.NO_PROGRESS_TICKS * 3; i++) {
            assertEquals(EditorDirtyScanWait.Step.WAIT, wait.tick(missing--), "tick " + i);
        }
        assertEquals(EditorDirtyScanWait.Step.SCAN, wait.tick(0));
    }

    @Test
    @DisplayName("slow progress still ends at the overall cap")
    void cappedOverall() {
        EditorDirtyScanWait wait = new EditorDirtyScanWait();
        int missing = 100_000;
        for (int i = 1; i < EditorDirtyScanWait.MAX_TICKS; i++) {
            assertEquals(EditorDirtyScanWait.Step.WAIT, wait.tick(missing--), "tick " + i);
        }
        assertEquals(EditorDirtyScanWait.Step.SCAN_TIMED_OUT, wait.tick(missing));
        assertEquals(EditorDirtyScanWait.MAX_TICKS, wait.waitedTicks());
    }

    @Test
    @DisplayName("more chunks going missing is not progress")
    void growthIsNotProgress() {
        EditorDirtyScanWait wait = new EditorDirtyScanWait();
        wait.tick(5);
        for (int i = 1; i < EditorDirtyScanWait.NO_PROGRESS_TICKS; i++) wait.tick(5 + i);
        assertEquals(EditorDirtyScanWait.Step.SCAN_TIMED_OUT, wait.tick(500));
    }

    @Test
    @DisplayName("a plot inside one chunk spans that chunk only")
    void oneChunkPlot() {
        Set<Long> out = new LinkedHashSet<>();
        EditorPlotSnapshots.chunksSpanned(new BlockPos(18, 64, 33), 9, 5, out);
        assertEquals(Set.of(ChunkPos.asLong(1, 2)), out);
    }

    @Test
    @DisplayName("a plot across chunk borders, negative side included, spans every chunk it touches")
    void plotAcrossBorders() {
        Set<Long> out = new LinkedHashSet<>();
        // x -3..14 -> chunks -1..0; z 30..33 -> chunks 1..2
        EditorPlotSnapshots.chunksSpanned(new BlockPos(-3, 64, 30), 18, 4, out);
        assertEquals(Set.of(ChunkPos.asLong(-1, 1), ChunkPos.asLong(-1, 2),
            ChunkPos.asLong(0, 1), ChunkPos.asLong(0, 2)), out);
    }

    @Test
    @DisplayName("a zero-sized footprint still counts the chunk its origin is in")
    void emptyFootprint() {
        Set<Long> out = new LinkedHashSet<>();
        EditorPlotSnapshots.chunksSpanned(new BlockPos(0, 64, 0), 0, 0, out);
        assertEquals(Set.of(ChunkPos.asLong(0, 0)), out);
    }
}

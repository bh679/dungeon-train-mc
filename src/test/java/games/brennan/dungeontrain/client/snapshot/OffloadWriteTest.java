package games.brennan.dungeontrain.client.snapshot;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link OffloadWrite}: the hand-over rules behind the ride photos' background disk write. A
 * hand-stepped executor stands in for the worker, so "the write has not landed yet" is exact.
 */
final class OffloadWriteTest {

    /** Queues jobs; {@link #runAll()} runs them, standing in for the worker finishing. */
    private static final class SteppedExecutor implements Executor {
        final Deque<Runnable> queue = new ArrayDeque<>();
        @Override public void execute(Runnable r) { queue.add(r); }
        void runAll() { while (!queue.isEmpty()) queue.poll().run(); }
    }

    @Test
    @DisplayName("a second start while a write runs is refused (never flushed twice)")
    void doubleStartRefused() {
        SteppedExecutor worker = new SteppedExecutor();
        OffloadWrite<String> w = new OffloadWrite<>();
        assertTrue(w.start(() -> "a.png", worker));
        assertFalse(w.start(() -> "b.png", worker));
        assertEquals(1, worker.queue.size());
        assertEquals(OffloadWrite.Status.RUNNING, w.poll().status());
        worker.runAll();
        OffloadWrite.Result<String> r = w.poll();
        assertEquals(OffloadWrite.Status.DONE, r.status());
        assertEquals("a.png", r.value());
        assertFalse(w.isRunning());
    }

    @Test
    @DisplayName("a failed write (null) reports FAILED and can be started again")
    void failedWriteRetries() {
        SteppedExecutor worker = new SteppedExecutor();
        OffloadWrite<String> w = new OffloadWrite<>();
        w.start(() -> null, worker);
        worker.runAll();
        assertEquals(OffloadWrite.Status.FAILED, w.poll().status());
        assertFalse(w.isRunning());
        assertTrue(w.start(() -> "retry.png", worker));
        worker.runAll();
        assertEquals("retry.png", w.poll().value());
    }

    @Test
    @DisplayName("a write that throws reports FAILED, not an exception into the tick")
    void throwingWriteFails() {
        SteppedExecutor worker = new SteppedExecutor();
        OffloadWrite<String> w = new OffloadWrite<>();
        w.start(() -> { throw new IllegalStateException("disk full"); }, worker);
        worker.runAll();
        OffloadWrite.Result<String> r = w.poll();
        assertEquals(OffloadWrite.Status.FAILED, r.status());
        assertNull(r.value());
    }

    @Test
    @DisplayName("abandoned before it lands: the file goes to cleanup once written")
    void abandonBeforeLanding() {
        SteppedExecutor worker = new SteppedExecutor();
        OffloadWrite<String> w = new OffloadWrite<>();
        List<String> deleted = new ArrayList<>();
        w.start(() -> "orphan.png", worker);
        w.abandon(deleted::add);
        assertFalse(w.isRunning());
        assertTrue(deleted.isEmpty());
        worker.runAll();
        assertEquals(List.of("orphan.png"), deleted);
        assertEquals(OffloadWrite.Status.IDLE, w.poll().status());
    }

    @Test
    @DisplayName("abandoned after landing but before collection: cleaned up at once")
    void abandonAfterLanding() {
        SteppedExecutor worker = new SteppedExecutor();
        OffloadWrite<String> w = new OffloadWrite<>();
        List<String> deleted = new ArrayList<>();
        w.start(() -> "landed.png", worker);
        worker.runAll();
        w.abandon(deleted::add);
        assertEquals(List.of("landed.png"), deleted);
    }

    @Test
    @DisplayName("a collected file is never deleted by a later abandon (texture release after DONE)")
    void collectedFileSurvivesAbandon() {
        SteppedExecutor worker = new SteppedExecutor();
        OffloadWrite<String> w = new OffloadWrite<>();
        List<String> deleted = new ArrayList<>();
        w.start(() -> "kept.png", worker);
        worker.runAll();
        assertEquals("kept.png", w.poll().value());
        w.abandon(deleted::add); // what releaseTexture() does right after completeFlush() takes the file
        assertTrue(deleted.isEmpty());
    }

    @Test
    @DisplayName("abandoning a failed write cleans nothing up")
    void abandonFailedWrite() {
        SteppedExecutor worker = new SteppedExecutor();
        OffloadWrite<String> w = new OffloadWrite<>();
        List<String> deleted = new ArrayList<>();
        w.start(() -> null, worker);
        w.abandon(deleted::add);
        worker.runAll();
        assertTrue(deleted.isEmpty());
    }

    @Test
    @DisplayName("await collects a running write and clears it; with none it is IDLE")
    void awaitCollects() {
        OffloadWrite<String> w = new OffloadWrite<>();
        assertEquals(OffloadWrite.Status.IDLE, w.await().status());
        w.start(() -> "now.png", Runnable::run);
        OffloadWrite.Result<String> r = w.await();
        assertEquals(OffloadWrite.Status.DONE, r.status());
        assertEquals("now.png", r.value());
        assertFalse(w.isRunning());
    }
}

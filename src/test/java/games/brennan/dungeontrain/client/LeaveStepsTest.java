package games.brennan.dungeontrain.client;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link LeaveSteps}: the server's share of a leave runs in order, never blocks the caller, always completes. */
final class LeaveStepsTest {

    /** A stand-in for the server thread's task queue: nothing runs until the test drains it. */
    private static final class ManualExecutor implements java.util.concurrent.Executor {
        final Queue<Runnable> tasks = new ArrayDeque<>();

        @Override
        public void execute(Runnable task) {
            tasks.add(task);
        }

        void runNext() {
            tasks.remove().run();
        }
    }

    @Test
    @DisplayName("queueing runs nothing on the caller's thread")
    void queueDoesNotRun() {
        ManualExecutor server = new ManualExecutor();
        List<String> ran = new ArrayList<>();
        CompletableFuture<Void> done = LeaveSteps.queue(server, List.of(
                new LeaveSteps.Step("a", () -> ran.add("a")),
                new LeaveSteps.Step("b", () -> ran.add("b"))));
        assertTrue(ran.isEmpty());
        assertFalse(done.isDone());
        assertEquals(2, server.tasks.size());
    }

    @Test
    @DisplayName("steps run in the order given and the future completes after the last")
    void orderAndCompletion() {
        ManualExecutor server = new ManualExecutor();
        List<String> ran = new ArrayList<>();
        CompletableFuture<Void> done = LeaveSteps.queue(server, List.of(
                new LeaveSteps.Step("no-save flag", () -> ran.add("noSave")),
                new LeaveSteps.Step("train drain", () -> ran.add("drain"))));
        server.runNext();
        assertEquals(List.of("noSave"), ran);
        assertFalse(done.isDone(), "the drain has not run yet");
        server.runNext();
        assertEquals(List.of("noSave", "drain"), ran);
        assertTrue(done.isDone());
    }

    @Test
    @DisplayName("a step that throws does not stop the drain or the leave")
    void failureIsContained() {
        ManualExecutor server = new ManualExecutor();
        List<String> ran = new ArrayList<>();
        CompletableFuture<Void> done = LeaveSteps.queue(server, List.of(
                new LeaveSteps.Step("no-save flag", () -> {
                    throw new IllegalStateException("boom");
                }),
                new LeaveSteps.Step("train drain", () -> ran.add("drain"))));
        server.runNext();
        server.runNext();
        assertEquals(List.of("drain"), ran);
        assertTrue(done.isDone());
        assertFalse(done.isCompletedExceptionally());
    }

    @Test
    @DisplayName("no steps: already complete")
    void empty() {
        assertTrue(LeaveSteps.queue(new ManualExecutor(), List.of()).isDone());
    }
}

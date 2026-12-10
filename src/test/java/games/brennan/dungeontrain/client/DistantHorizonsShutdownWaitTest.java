package games.brennan.dungeontrain.client;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The pure rules behind {@link DistantHorizonsShutdownWait}: who counts as a busy worker, and when to stop waiting. */
final class DistantHorizonsShutdownWaitTest {

    private static StackTraceElement frame(String cls, String method) {
        return new StackTraceElement(cls, method, null, 1);
    }

    @Test
    @DisplayName("a worker inside a pool task is busy; an idle pool thread is not")
    void runningTask() {
        StackTraceElement[] busy = {
                frame("java.util.concurrent.CompletableFuture", "join"),
                frame("com.seibel.distanthorizons.core.util.threading.PriorityTaskPicker$TrackedRunnable", "run"),
                frame("java.util.concurrent.ThreadPoolExecutor", "runWorker")};
        StackTraceElement[] idle = {
                frame("java.util.concurrent.LinkedBlockingQueue", "take"),
                frame("java.util.concurrent.ThreadPoolExecutor", "getTask")};
        assertTrue(DistantHorizonsShutdownWait.runningTask(busy));
        assertFalse(DistantHorizonsShutdownWait.runningTask(idle));
    }

    @Test
    @DisplayName("only waiting states count as parked")
    void parked() {
        assertTrue(DistantHorizonsShutdownWait.parked(Thread.State.WAITING));
        assertTrue(DistantHorizonsShutdownWait.parked(Thread.State.TIMED_WAITING));
        assertFalse(DistantHorizonsShutdownWait.parked(Thread.State.RUNNABLE));
        assertFalse(DistantHorizonsShutdownWait.parked(Thread.State.BLOCKED));
    }

    @Test
    @DisplayName("one look at a running worker restarts the count")
    void stuckCount() {
        int stuck = DistantHorizonsShutdownWait.nextStuckCount(0, true);
        assertEquals(1, stuck);
        assertEquals(0, DistantHorizonsShutdownWait.nextStuckCount(stuck, false));
        assertEquals(DistantHorizonsShutdownWait.STUCK_LOOKS, DistantHorizonsShutdownWait.nextStuckCount(stuck, true));
    }
}

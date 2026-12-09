package games.brennan.dungeontrain.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Ends Distant Horizons' wait for its worker threads early when they cannot finish
 * ({@code DhPoolShutdownWaitMixin}).
 *
 * <p>Leaving a world, DH shuts its thread pools down on the render thread and waits up to 5 s for
 * each pool's running tasks ({@code PriorityTaskPicker.shutdownNow}). A "Render Loader" worker in
 * the middle of {@code LodRenderSection.uploadRenderDataToGpuAsync} is itself waiting for a GPU
 * upload that only the render thread performs, so the two wait on each other until the 5 s runs out
 * and DH force-stops the pool. Measured on DH 3.3.3: the game shows no frame for that whole time, and
 * player logs show the same 5.0 to 5.6 s gap on every leave it happens in.</p>
 *
 * <p>This keeps DH's wait but looks at its workers while it waits. After {@link #GRACE_MILLIS}, if on
 * two looks in a row every busy DH worker is parked (none running, none doing IO), nothing DH is
 * waiting for can arrive while the render thread stands here, so it reports "not terminated" and DH
 * goes on to the force-stop it would have reached at 5 s. A worker that is running (a LOD save to
 * disk, for one) keeps the wait going up to DH's own timeout, so nothing that could have finished is
 * cut short. Off the render thread the wait is DH's own, untouched.</p>
 *
 * <p>{@code -Ddungeontrain.dh_shutdown_wait=false} turns it off, to measure DH as shipped.</p>
 */
public final class DistantHorizonsShutdownWait {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** How long DH's workers always get before anyone looks at them. */
    static final long GRACE_MILLIS = 150;
    /** How long each wait between looks lasts. */
    static final long SLICE_MILLIS = 50;
    /** Looks in a row that must find every busy worker parked. */
    static final int STUCK_LOOKS = 2;

    static final String ENABLED_PROPERTY = "dungeontrain.dh_shutdown_wait";
    private static final boolean ENABLED = !"false".equalsIgnoreCase(System.getProperty(ENABLED_PROPERTY));

    /** DH names every thread it starts with this prefix. */
    private static final String DH_THREAD_PREFIX = "DH-";
    /** The frame a DH pool worker has on its stack while it runs a task. */
    private static final String TASK_FRAME_CLASS = "PriorityTaskPicker$TrackedRunnable";

    private DistantHorizonsShutdownWait() {}

    /** Stands in for {@code executor.awaitTermination(timeout, unit)} inside DH's pool shutdown. */
    public static boolean await(ExecutorService executor, long timeout, TimeUnit unit) throws InterruptedException {
        if (!ENABLED || !RenderSystem.isOnRenderThread()) {
            return executor.awaitTermination(timeout, unit);
        }
        long start = System.nanoTime();
        long capNanos = unit.toNanos(timeout);
        int stuck = 0;
        while (true) {
            long leftNanos = capNanos - (System.nanoTime() - start);
            if (leftNanos <= 0) return false;
            long slice = Math.min(TimeUnit.MILLISECONDS.toNanos(SLICE_MILLIS), leftNanos);
            if (executor.awaitTermination(slice, TimeUnit.NANOSECONDS)) return true;
            long elapsedMillis = (System.nanoTime() - start) / 1_000_000;
            if (elapsedMillis < GRACE_MILLIS) continue;
            stuck = nextStuckCount(stuck, busyWorkersAllParked());
            if (stuck >= STUCK_LOOKS) {
                LOGGER.info("[DungeonTrain] Distant Horizons pool shutdown: the workers of {} are waiting on the "
                        + "render thread; not waiting the remaining {} ms for them", executor,
                        (capNanos / 1_000_000) - elapsedMillis);
                return false;
            }
        }
    }

    /** The run of looks that found every busy worker parked, after one more look. */
    static int nextStuckCount(int stuck, boolean allParked) {
        return allParked ? stuck + 1 : 0;
    }

    private static boolean busyWorkersAllParked() {
        int busy = 0;
        for (Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
            Thread thread = e.getKey();
            if (!thread.getName().startsWith(DH_THREAD_PREFIX) || !runningTask(e.getValue())) continue;
            busy++;
            if (!parked(thread.getState())) return false;
        }
        // No busy worker at all means the pool is about to report terminated by itself: keep waiting.
        return busy > 0;
    }

    static boolean runningTask(StackTraceElement[] stack) {
        for (StackTraceElement frame : stack) {
            if (frame.getClassName().endsWith(TASK_FRAME_CLASS)) return true;
        }
        return false;
    }

    /** Waiting for something else to happen, as opposed to running or queued for a lock. */
    static boolean parked(Thread.State state) {
        return state == Thread.State.WAITING || state == Thread.State.TIMED_WAITING;
    }
}

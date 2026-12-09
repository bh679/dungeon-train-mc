package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Queues the server thread's share of leaving a world, one task per step, in the order given, and
 * never waits. The order is the point: the Sable train drain must run after the no-save flag and
 * before the client disconnects (see {@link DeathScreenLayoutHandler}). A step that throws is logged
 * and does not stop the steps after it, and the returned future still completes: every step is
 * best-effort, and a leave that never finishes is worse than one that skipped a step.
 */
final class LeaveSteps {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** One named step, so a failure's log line says which. */
    record Step(String name, Runnable action) {}

    private LeaveSteps() {}

    /** Queue {@code steps} on {@code server}; the future completes when the last one has run. */
    static CompletableFuture<Void> queue(Executor server, List<Step> steps) {
        CompletableFuture<Void> last = CompletableFuture.completedFuture(null);
        for (Step step : steps) {
            CompletableFuture<Void> done = new CompletableFuture<>();
            server.execute(() -> {
                try {
                    step.action().run();
                } catch (Throwable t) {
                    LOGGER.warn("DeathScreenLayout: leave step '{}' failed; carrying on", step.name(), t);
                } finally {
                    done.complete(null);
                }
            });
            last = done;
        }
        return last;
    }
}

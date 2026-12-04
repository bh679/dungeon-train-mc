package games.brennan.dungeontrain.client.snapshot;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * One photo's background disk write: at most one job, started on a worker and collected on the
 * client thread. Pure (no Minecraft types) so the hand-over rules are unit-tested.
 *
 * <p>The rules that keep a photo from being lost or written twice:</p>
 * <ul>
 *   <li>{@link #start} refuses while a job is running, so a photo is never flushed twice.</li>
 *   <li>{@link #poll} forgets the job before it hands back a result, so a later {@link #abandon}
 *       can never delete a file the photo has already taken as its own.</li>
 *   <li>A {@code null} result or an exception is {@link Status#FAILED}: the caller keeps the photo in
 *       memory and may {@link #start} again later.</li>
 *   <li>{@link #abandon} hands a result nobody will take to {@code cleanup} (delete the orphan file)
 *       whenever it lands, even if that is after the abandon.</li>
 * </ul>
 *
 * <p>Not thread-safe: {@code start}, {@code poll}, {@code await} and {@code abandon} are called from one
 * thread (the client thread). Only the job itself runs on the worker.</p>
 */
public final class OffloadWrite<P> {

    public enum Status { IDLE, RUNNING, DONE, FAILED }

    /** What {@link #poll} or {@link #await} found; {@code value} is set only for {@link Status#DONE}. */
    public record Result<P>(Status status, P value) {
        static <P> Result<P> of(Status status) { return new Result<>(status, null); }
    }

    private CompletableFuture<P> job;

    /** True while a job has been started and not yet collected or abandoned. */
    public boolean isRunning() {
        return job != null;
    }

    /** Start {@code write} on {@code worker}; {@code false} (and nothing started) if a job is already running. */
    public boolean start(Supplier<P> write, Executor worker) {
        if (job != null) return false;
        job = CompletableFuture.supplyAsync(write, worker);
        return true;
    }

    /**
     * Collect a finished job without waiting. {@link Status#RUNNING} while it is still going;
     * {@link Status#IDLE} when there is none. On DONE or FAILED the job is forgotten first.
     */
    public Result<P> poll() {
        CompletableFuture<P> current = job;
        if (current == null) return Result.of(Status.IDLE);
        if (!current.isDone()) return Result.of(Status.RUNNING);
        job = null;
        return outcome(current);
    }

    /** Wait for the running job and collect it; {@link Status#IDLE} when there is none. */
    public Result<P> await() {
        CompletableFuture<P> current = job;
        if (current == null) return Result.of(Status.IDLE);
        job = null;
        try {
            current.join();
        } catch (Exception ignored) {
            // reported as FAILED below
        }
        return outcome(current);
    }

    /** Give up the running job: its result, whenever it lands, goes to {@code cleanup} instead. */
    public void abandon(Consumer<P> cleanup) {
        CompletableFuture<P> current = job;
        job = null;
        if (current == null) return;
        current.thenAccept(value -> {
            if (value != null) cleanup.accept(value);
        });
    }

    private static <P> Result<P> outcome(CompletableFuture<P> done) {
        try {
            P value = done.join();
            return value == null ? Result.of(Status.FAILED) : new Result<>(Status.DONE, value);
        } catch (Exception e) {
            return Result.of(Status.FAILED);
        }
    }
}

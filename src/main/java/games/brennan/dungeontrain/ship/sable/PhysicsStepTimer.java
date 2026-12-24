package games.brennan.dungeontrain.ship.sable;

import java.util.concurrent.atomic.LongAdder;

/**
 * Accumulates the cost of Sable's native physics step so the {@code [mspt]} line can attribute it
 * directly ({@code physMs=}) instead of the jstack sampling that found it: on 2026-09-18 ~70% of
 * the single-player server thread sat inside {@code Rapier3D.step} while a survival rider's digs
 * landed seconds late, and nothing in the log said so.
 *
 * <p>Fed by {@code RapierPipelineTimingMixin}: {@code physicsTick} (one native step per substep)
 * adds its wall time to {@link #stepNanos}; {@code handleBlockChange} (the per-block voxel-collider
 * update a mined or placed block on a carriage triggers) bumps {@link #blockChanges}; {@code ColliderBatch}
 * reports the per-block updates it deferred over a carriage stamp ({@link #batchedBlockChanges}) and
 * the whole-section uploads it replaced them with ({@link #colliderRebuilds}). Drained once
 * per {@code [mspt]} window by {@code TrainTickEvents}, so the reported step time is the mean per
 * tick over that window. Every counter is process-wide, and Sable steps every level each tick,
 * sub-levels or not (the Nether, the End and Deeper Dark run two substeps each, since the substep
 * tuner only touches the train's level). So {@code physMs=} is all dimensions together; the train
 * level's own step is {@code phys=} on the {@code [mspt.phases]} line, or {@code physMs} minus
 * {@code otherDimsPhysMs}.</p>
 *
 * <p>{@link LongAdder}: the writers are on the server thread and the reader is too, but the
 * command thread may read a status snapshot; an adder keeps that a plain, lock-free read.</p>
 */
public final class PhysicsStepTimer {

    private static final LongAdder stepNanos = new LongAdder();
    private static final LongAdder blockChanges = new LongAdder();
    private static final LongAdder reanchors = new LongAdder();
    private static final LongAdder colliderRebuilds = new LongAdder();
    private static final LongAdder batchedBlockChanges = new LongAdder();
    private static final LongAdder blockChangeNanos = new LongAdder();
    private static final LongAdder stepDeferredBlockChanges = new LongAdder();
    private static final LongAdder stepCpuNanos = new LongAdder();
    private static final LongAdder steps = new LongAdder();
    private static final java.util.concurrent.atomic.AtomicLong stepMaxNanos = new java.util.concurrent.atomic.AtomicLong();

    private PhysicsStepTimer() {}

    /**
     * Called by {@code TrainTransformProvider} on every {@code [reanchor]} — a carriage that
     * rejoined its siblings by extrapolation after a tick gap. A pair re-anchoring every 160 ticks
     * ran alongside 100–200 ms physics steps in a player log of 28 Sep 2026; counting it per
     * window puts that next to {@code physMs=} without grepping two log lines together.
     */
    public static void countReanchor() {
        reanchors.increment();
    }

    /** Called by the timing mixin at the end of every {@code physicsTick}. */
    public static void addStepNanos(long nanos) {
        if (nanos > 0) stepNanos.add(nanos);
    }

    /**
     * Called by the timing mixin beside {@link #addStepNanos} with the CPU time the calling thread
     * itself burned inside the step. Sable's native step hands its work to a rayon worker pool and
     * waits, so wall time far above this means the step was waiting on other threads, not working.
     */
    public static void addStepCpuNanos(long wallNanos, long cpuNanos) {
        steps.increment();
        if (cpuNanos > 0) stepCpuNanos.add(cpuNanos);
        stepMaxNanos.accumulateAndGet(wallNanos, Math::max);
    }

    /**
     * Called by the timing mixin on every {@code handleBlockChange} that reached the pipeline — the
     * un-batched per-block updates (mining, placing, redstone, explosions). Block changes a
     * {@link ColliderBatch} scope deferred are counted by {@link #addBatchedBlockChanges} instead.
     */
    public static void countBlockChange() {
        blockChanges.increment();
    }

    /**
     * Called by {@code SubLevelPhysicsBlockChangeBatchMixin} with the wall time of one whole
     * {@code SubLevelPhysicsSystem.handleBlockChange} — Sable's ticket, mass and collider work for
     * one block, batched or not.
     */
    public static void addBlockChangeNanos(long nanos) {
        if (nanos > 0) blockChangeNanos.add(nanos);
    }

    /** Called by {@link ColliderBatch} once per chunk section it re-uploaded whole. */
    public static void countColliderRebuild() {
        colliderRebuilds.increment();
    }

    /** Called by {@link ColliderBatch} at scope exit with how many per-block updates it skipped. */
    public static void addBatchedBlockChanges(long n) {
        if (n > 0) batchedBlockChanges.add(n);
    }

    /**
     * Called by {@link ColliderBatch} at the exit of a physics-step scope with how many block changes
     * a collision callback made inside Sable's native step — each one a change that used to re-enter
     * Rapier while it held its world lock. Non-zero means the deadlock path fired and was deferred.
     */
    public static void addStepDeferredBlockChanges(long n) {
        if (n > 0) stepDeferredBlockChanges.add(n);
    }

    /** One drained {@code [mspt]} window. */
    public record Window(long stepNanos, long blockChanges, long reanchors,
                         long colliderRebuilds, long batchedBlockChanges, long blockChangeNanos,
                         long stepDeferredBlockChanges, long stepCpuNanos, long steps, long stepMaxNanos) {
        /** Mean CPU time per tick the stepping thread itself spent inside the native step, in ms. */
        public double avgStepCpuMs(int ticks) {
            return ticks <= 0 ? 0.0 : stepCpuNanos / 1_000_000.0 / ticks;
        }

        /** The longest single native step of the window, in ms. */
        public double stepMaxMs() {
            return stepMaxNanos / 1_000_000.0;
        }

        /** Total wall time of Sable's per-block handling over the window, in ms. */
        public double blockChangeMs() {
            return blockChangeNanos / 1_000_000.0;
        }

        /** Mean native-step wall time per tick over a window of {@code ticks} ticks, in ms. */
        public double avgStepMs(int ticks) {
            return ticks <= 0 ? 0.0 : stepNanos / 1_000_000.0 / ticks;
        }
    }

    /** Read and reset every counter — call from exactly one place per window. */
    public static Window drain() {
        return new Window(stepNanos.sumThenReset(), blockChanges.sumThenReset(), reanchors.sumThenReset(),
            colliderRebuilds.sumThenReset(), batchedBlockChanges.sumThenReset(), blockChangeNanos.sumThenReset(),
            stepDeferredBlockChanges.sumThenReset(), stepCpuNanos.sumThenReset(), steps.sumThenReset(),
            stepMaxNanos.getAndSet(0));
    }
}

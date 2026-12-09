package games.brennan.dungeontrain.util;

import java.util.function.LongSupplier;

/**
 * Tells a whole-process pause from a stalled thread, using the watchdog's own lateness.
 *
 * <p>A stall watchdog sleeps a fixed interval between samples. If only the watched thread is stuck
 * (a slow save, a chunk load) the watchdog still wakes on time. If the whole process stopped (a
 * garbage collection, the OS swapping or suspending it, a laptop lid) the watchdog was stopped too
 * and wakes late by about as long. So the largest lateness seen during a stall, next to the stall's
 * length, says which it was; the garbage-collection pause time over the same stretch says whether
 * the collector was the cause.</p>
 *
 * <p>Until December 2026 that question could only be answered from other threads' timestamps in
 * {@code debug.log}, and the 512 KB tail a bug report attaches did not reach back to the stall for
 * 279 of 361 server stalls in that month's sweep. These figures go on the watchdog's own WARN
 * lines, which are in {@code latest.log}.</p>
 *
 * <p>One instance per watchdog thread; not thread-safe. Minecraft-free, unit-tested.</p>
 */
public final class PauseEvidence {

    /** A wake this late is reported as a process pause even when no stall was. */
    public static final long PAUSE_LOG_MS = 500;

    private final LongSupplier gcTotalMillis;
    private long maxLateMs;
    private long gcAtEpisodeStart;
    private long gcAtLastWake;
    private long lastWakeGcMs;
    private long lastLateMs;

    /** {@code gcTotalMillis}: the JVM's cumulative GC pause time, e.g. {@code ServerLoadSampler::gcPauseMillisTotal}. */
    public PauseEvidence(LongSupplier gcTotalMillis) {
        this.gcTotalMillis = gcTotalMillis;
        long gc = gcTotalMillis.getAsLong();
        this.gcAtEpisodeStart = gc;
        this.gcAtLastWake = gc;
    }

    /** How late a sleep of {@code intervalMs} that actually took {@code sleptMs} ended; never negative. */
    public static long lateMs(long sleptMs, long intervalMs) {
        return Math.max(0, sleptMs - intervalMs);
    }

    /** Call first thing after each sleep, with the time the sleep alone took. Returns the lateness. */
    public long onWake(long sleptMs, long intervalMs) {
        long late = lateMs(sleptMs, intervalMs);
        lastLateMs = late;
        if (late > maxLateMs) maxLateMs = late;
        long gc = gcTotalMillis.getAsLong();
        lastWakeGcMs = Math.max(0, gc - gcAtLastWake);
        gcAtLastWake = gc;
        return late;
    }

    /**
     * The watched thread moved on: what follows is a new stretch. Call after reading the old one.
     * The sleep that just ended is kept in the new stretch, because the watched thread's new tick
     * or frame began somewhere inside it: a pause in that sleep belongs to whatever stall follows.
     */
    public void startEpisode() {
        maxLateMs = lastLateMs;
        gcAtEpisodeStart = gcAtLastWake - lastWakeGcMs;
    }

    /** Largest lateness since {@link #startEpisode}. */
    public long maxLateMs() {
        return maxLateMs;
    }

    /** GC pause time since {@link #startEpisode}, as of the last wake. */
    public long gcMs() {
        return Math.max(0, gcAtLastWake - gcAtEpisodeStart);
    }

    /** GC pause time that accrued during the sleep the last {@link #onWake} closed. */
    public long lastWakeGcMs() {
        return lastWakeGcMs;
    }

    /** {@code " watchdogLateMs=N gcMs=M"}, the suffix both watchdogs put on their stall lines. */
    public String suffix() {
        return " watchdogLateMs=" + maxLateMs + " gcMs=" + gcMs();
    }
}

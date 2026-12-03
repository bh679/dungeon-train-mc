package games.brennan.dungeontrain.train;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.Arrays;

/**
 * Where one tick of {@link TrainCarriageAppender#onLevelTick} spent its time, for the
 * {@code [stuck.appender]} debug line {@code TrainTickEvents} writes when the appender takes 50 ms or more.
 *
 * <p><b>Why.</b> Player Lag reports carried only the appender's total. Its phases, and the server thread's
 * CPU time beside the wall time, say which part of a slow append to fix and whether the time was the
 * mod's work or a busy machine (Dec 2026: on an overloaded test box, slow appender ticks got only 20-46%
 * of their wall time as CPU).</p>
 *
 * <p>Server thread only. {@link #reset()} at the start of the appender tick, {@link #add} as each phase
 * ends ({@link #addCpu} beside it where CPU is tracked), {@link #summary()} when the tick is slow. Phases
 * nest (a spawn's clear/place/assemble/contents sit inside {@link Phase#SPAWN}, which sits inside
 * {@link Phase#UPDATE}), so the parts do not add up to the total.</p>
 */
public final class AppenderPhases {

    /** One timed step. The short name is what the log line prints. */
    public enum Phase {
        ADOPT("adopt"),
        TRACKER("tracker"),
        DIST_GATE("distGate"),
        DEFERRED_ENTITIES("deferEnt"),
        UPDATE("update"),
        WINDOW("window"),
        RELOAD("reload"),
        FOOTPRINT("footprint"),
        SPAWN("spawn"),
        CLEAR("clear"),
        PLACE("place"),
        ASSEMBLE("assemble"),
        CONTENTS("contents"),
        COLLIDER("collider");

        final String label;

        Phase(String label) {
            this.label = label;
        }
    }

    private static final Phase[] PHASES = Phase.values();
    private static final long[] NANOS = new long[PHASES.length];
    private static final long[] CPU_NANOS = new long[PHASES.length];
    private static final int[] COUNTS = new int[PHASES.length];
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();
    private static final boolean CPU_SUPPORTED = cpuSupported();

    private AppenderPhases() {}

    private static boolean cpuSupported() {
        try {
            return THREADS.isCurrentThreadCpuTimeSupported() && THREADS.isThreadCpuTimeEnabled();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Start of an appender tick: forget the last one. */
    public static void reset() {
        Arrays.fill(NANOS, 0L);
        Arrays.fill(CPU_NANOS, 0L);
        Arrays.fill(COUNTS, 0);
    }

    /** Charge {@code phase} with the wall time since {@code startNanos}; returns now, for chaining. */
    public static long add(Phase phase, long startNanos) {
        long now = System.nanoTime();
        NANOS[phase.ordinal()] += now - startNanos;
        COUNTS[phase.ordinal()]++;
        return now;
    }

    /** This thread's CPU time in nanoseconds, or 0 where the JVM cannot tell. */
    public static long cpuNow() {
        return CPU_SUPPORTED ? THREADS.getCurrentThreadCpuTime() : 0L;
    }

    /** Charge {@code phase} with this thread's CPU since {@code startCpuNanos}; returns now, for chaining. */
    public static long addCpu(Phase phase, long startCpuNanos) {
        long now = cpuNow();
        CPU_NANOS[phase.ordinal()] += now - startCpuNanos;
        return now;
    }

    /**
     * {@code name=ms} for every phase of 1 ms or more, {@code xN} when it ran more than once and
     * {@code /cpuN} where its CPU was tracked; "-" when nothing reached 1 ms.
     */
    public static String summary() {
        StringBuilder out = new StringBuilder();
        for (Phase phase : PHASES) {
            int i = phase.ordinal();
            long ms = NANOS[i] / 1_000_000L;
            if (ms < 1) continue;
            if (out.length() > 0) out.append(' ');
            out.append(phase.label).append('=').append(ms);
            if (COUNTS[i] > 1) out.append('x').append(COUNTS[i]);
            long cpuMs = CPU_NANOS[i] / 1_000_000L;
            if (cpuMs > 0) out.append("/cpu").append(cpuMs);
        }
        return out.length() == 0 ? "-" : out.toString();
    }
}

package games.brennan.dungeontrain.perf;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;

/**
 * Whether the machine had CPU to spare during an {@code [mspt]} window. A sweep of 16-24 Dec 2026
 * found 18 players whose Sable step took 20-35 ms on short trains, almost all on 4 to 8 logical
 * cores: the native step runs on a rayon worker pool, so it slows when worldgen, rendering or
 * another program holds the cores, and nothing in the log said how busy they were.
 *
 * <p>{@link #drain} is read once per window on the server thread: the JVM's CPU time since the last
 * call as "cores in use", and the whole system's load as a 0..1 share. Both come from the
 * {@code com.sun.management} bean and read as -1 on a JVM without it.</p>
 */
public final class CpuLoadSampler {

    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();
    private static final boolean THREAD_CPU = threadCpuSupported();
    private static final com.sun.management.OperatingSystemMXBean OS = osBean();

    private static long lastProcessCpuNanos = -1;
    private static long lastWallNanos;

    private CpuLoadSampler() {}

    /** One window: cores the game used (CPU seconds per wall second), system-wide load 0..1, logical cores. */
    public record Window(double processCores, double systemLoad, int cores) {}

    /** CPU time of the calling thread in ns, or -1 where the JVM cannot read it. */
    public static long threadCpuNanos() {
        return THREAD_CPU ? THREADS.getCurrentThreadCpuTime() : -1;
    }

    /** Read and reset; the first call reports -1 for the process figure. Server thread only. */
    public static Window drain() {
        int cores = Runtime.getRuntime().availableProcessors();
        if (OS == null) return new Window(-1, -1, cores);
        long cpu = OS.getProcessCpuTime();
        long now = System.nanoTime();
        double processCores = -1;
        if (lastProcessCpuNanos >= 0 && cpu >= 0 && now > lastWallNanos) {
            processCores = (cpu - lastProcessCpuNanos) / (double) (now - lastWallNanos);
        }
        lastProcessCpuNanos = cpu;
        lastWallNanos = now;
        return new Window(processCores, OS.getCpuLoad(), cores);
    }

    private static boolean threadCpuSupported() {
        try {
            return THREADS.isCurrentThreadCpuTimeSupported() && THREADS.isThreadCpuTimeEnabled();
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    private static com.sun.management.OperatingSystemMXBean osBean() {
        try {
            return ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean b ? b : null;
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }
}

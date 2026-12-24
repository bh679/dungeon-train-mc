package games.brennan.dungeontrain.perf;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class CpuLoadSamplerTest {

    @Test
    @DisplayName("thread CPU clock never runs backwards, and -1 means unsupported")
    void threadCpuClock() {
        long a = CpuLoadSampler.threadCpuNanos();
        long sink = 0;
        for (int i = 0; i < 2_000_000; i++) sink += i ^ (sink >>> 3);
        long b = CpuLoadSampler.threadCpuNanos();
        assertTrue(a == -1 ? b == -1 : b >= a, "a=" + a + " b=" + b + " sink=" + sink);
    }

    @Test
    @DisplayName("a window reports this JVM's cores and sane loads")
    void window() {
        CpuLoadSampler.drain();
        long sink = 0;
        for (int i = 0; i < 5_000_000; i++) sink += i ^ (sink >>> 3);
        CpuLoadSampler.Window w = CpuLoadSampler.drain();
        assertEquals(Runtime.getRuntime().availableProcessors(), w.cores());
        // -1 where the JVM has no com.sun.management bean; otherwise CPU seconds per second.
        assertTrue(w.processCores() == -1 || (w.processCores() >= 0 && w.processCores() <= w.cores() * 2.0),
            "processCores=" + w.processCores() + " sink=" + sink);
        assertTrue(w.systemLoad() <= 1.0, "systemLoad=" + w.systemLoad());
    }
}

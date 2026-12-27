package games.brennan.dungeontrain.client.dhperf;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DhHardwareGuessTest {

    private static final long PLENTY_HEAP = 8L * 1024 * 1024 * 1024;
    private static final long UNKNOWN = DhHardwareGuess.VIDEO_MEMORY_UNKNOWN;

    @Test
    void integratedChipsAreWeak() {
        for (String renderer : new String[] {
                "AMD Radeon(TM) Graphics",          // report WF36XY45's Ryzen 7 7735HS
                "AMD Radeon Graphics",
                "Intel(R) UHD Graphics 620",
                "Intel(R) HD Graphics 4000",
                "Intel(R) Iris(R) Xe Graphics",
                "Mesa Intel(R) UHD Graphics (CML GT2)",
                "AMD Radeon(TM) Vega 8 Graphics",
                "llvmpipe (LLVM 15.0.7, 256 bits)"}) {
            assertTrue(DhHardwareGuess.isWeak(renderer, PLENTY_HEAP, UNKNOWN), renderer);
            assertEquals(DhHardwareGuess.Reason.INTEGRATED_GRAPHICS,
                DhHardwareGuess.reason(renderer, PLENTY_HEAP, UNKNOWN), renderer);
        }
    }

    @Test
    void discreteAndAppleChipsAreNotWeak() {
        for (String renderer : new String[] {
                "NVIDIA GeForce RTX 3060/PCIe/SSE2",
                "AMD Radeon RX 6600 XT",
                "AMD Radeon RX Vega 64",
                "Radeon RX 580 Series",
                "Intel(R) Arc(TM) A750 Graphics",
                "Apple M2 Pro",
                ""}) {
            assertFalse(DhHardwareGuess.isWeak(renderer, PLENTY_HEAP, UNKNOWN), renderer);
        }
    }

    @Test
    void nullRendererIsNotWeak() {
        assertFalse(DhHardwareGuess.isWeak(null, PLENTY_HEAP, UNKNOWN));
    }

    @Test
    void lowGameMemoryIsWeak() {
        long reportHeap = 3_700L * 1024 * 1024;     // WF36XY45 again: a 3.7 GB heap
        assertEquals(DhHardwareGuess.Reason.LOW_GAME_MEMORY,
            DhHardwareGuess.reason("NVIDIA GeForce RTX 3060", reportHeap, UNKNOWN));
        // A launcher's "4 GB" reads a little under 4096 MiB; it is not weak.
        assertFalse(DhHardwareGuess.isWeak("NVIDIA GeForce RTX 3060", 4_000L * 1024 * 1024, UNKNOWN));
    }

    @Test
    void lowVideoMemoryIsWeakOnlyWhenReported() {
        assertEquals(DhHardwareGuess.Reason.LOW_VIDEO_MEMORY,
            DhHardwareGuess.reason("NVIDIA GeForce GT 1030", PLENTY_HEAP, 2048));
        assertFalse(DhHardwareGuess.isWeak("NVIDIA GeForce GT 1030", PLENTY_HEAP, UNKNOWN));
        assertFalse(DhHardwareGuess.isWeak("NVIDIA GeForce GTX 1650", PLENTY_HEAP, 4096));
    }
}

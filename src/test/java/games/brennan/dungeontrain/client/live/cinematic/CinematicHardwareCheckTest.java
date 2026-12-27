package games.brennan.dungeontrain.client.live.cinematic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CinematicHardwareCheckTest {

    private static final long GB = 1L << 30;

    @Test
    @DisplayName("An ordinary gaming computer is left on Auto")
    void capable() {
        assertFalse(CinematicHardwareCheck.weak(8, 4 * GB, 16 * GB, "NVIDIA GeForce RTX 3060/PCIe/SSE2"));
        assertFalse(CinematicHardwareCheck.weak(10, 4 * GB, 16 * GB, "Apple M1 Pro"));
        assertFalse(CinematicHardwareCheck.weak(4, 3 * GB, 8 * GB, "AMD Radeon RX 580"));
    }

    @Test
    @DisplayName("Too few cores, too little game memory or too little computer memory each count as weak")
    void weakNumbers() {
        assertTrue(CinematicHardwareCheck.weak(2, 4 * GB, 16 * GB, "NVIDIA GeForce GTX 1650"));
        assertTrue(CinematicHardwareCheck.weak(8, 2 * GB, 16 * GB, "NVIDIA GeForce GTX 1650"));
        assertTrue(CinematicHardwareCheck.weak(8, 4 * GB, 4 * GB, "NVIDIA GeForce GTX 1650"));
    }

    @Test
    @DisplayName("Launchers' 3072M and an 8 GB computer reporting a little under both pass")
    void roundedDownMemoryPasses() {
        assertFalse(CinematicHardwareCheck.weak(8, 3 * GB - 100 * (1L << 20), 8 * GB - 300 * (1L << 20), "AMD Radeon RX 580"));
    }

    @Test
    @DisplayName("Intel's built-in graphics count as weak; Intel Arc cards do not")
    void intelGraphics() {
        assertTrue(CinematicHardwareCheck.weak(8, 4 * GB, 16 * GB, "Intel(R) UHD Graphics 630"));
        assertTrue(CinematicHardwareCheck.weak(8, 4 * GB, 16 * GB, "Mesa Intel(R) Iris(R) Xe Graphics (TGL GT2)"));
        assertFalse(CinematicHardwareCheck.weak(8, 4 * GB, 16 * GB, "Intel(R) Arc(TM) A770 Graphics"));
    }

    @Test
    @DisplayName("Anything that cannot be read counts as fine")
    void unknownIsFine() {
        assertFalse(CinematicHardwareCheck.weak(0, 0, 0, null));
        assertFalse(CinematicHardwareCheck.weak(0, 0, 0, ""));
    }
}

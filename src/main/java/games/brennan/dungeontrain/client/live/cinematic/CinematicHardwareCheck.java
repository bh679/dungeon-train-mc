package games.brennan.dungeontrain.client.live.cinematic;

import java.util.Locale;

/**
 * Is this computer likely too weak to draw the world twice while streaming?
 *
 * <p>Asked once, the first time the game starts with this setting: a weak computer gets Cinematic
 * shots set to Off straight away, and the player can turn it back on. A guess from the few numbers
 * the game can read, so it leans towards leaving the setting alone: anything it cannot read counts
 * as fine.</p>
 */
public final class CinematicHardwareCheck {

    static final int MIN_CORES = 4;
    static final long MIN_HEAP_BYTES = 3L << 30;
    static final long MIN_RAM_BYTES = 8L << 30;

    private CinematicHardwareCheck() {}

    /**
     * @param cores        logical cores, 0 = unknown
     * @param heapBytes    the game's memory limit, 0 = unknown
     * @param ramBytes     the computer's memory, 0 = unknown
     * @param gpuRenderer  the graphics chip's name as the driver gives it, null or empty = unknown
     */
    public static boolean weak(int cores, long heapBytes, long ramBytes, String gpuRenderer) {
        if (cores > 0 && cores < MIN_CORES) return true;
        // A little under 3 GB still counts as 3: launchers hand out "3072M" and the JVM reports less.
        if (heapBytes > 0 && heapBytes < MIN_HEAP_BYTES - (256L << 20)) return true;
        if (ramBytes > 0 && ramBytes < MIN_RAM_BYTES - (512L << 20)) return true;
        return builtInIntelGraphics(gpuRenderer);
    }

    /**
     * Intel's built-in graphics (HD, UHD, Iris), which share the computer's memory and struggle with
     * one world draw. Intel Arc cards are separate and capable, so they pass.
     */
    static boolean builtInIntelGraphics(String gpuRenderer) {
        if (gpuRenderer == null || gpuRenderer.isBlank()) return false;
        String name = gpuRenderer.toLowerCase(Locale.ROOT);
        if (!name.contains("intel")) return false;
        return !name.contains("arc");
    }
}

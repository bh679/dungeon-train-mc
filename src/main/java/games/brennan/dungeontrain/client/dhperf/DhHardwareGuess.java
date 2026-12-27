package games.brennan.dungeontrain.client.dhperf;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The launch-time guess: is this machine too weak to carry Distant Horizons at its default quality?
 * A weak machine starts on the lowest quality and climbs only if its frame rate proves the guess
 * wrong ({@link DhPerformanceLadder}).
 *
 * <p><strong>The lists below are reasoned, not measured.</strong> They name the integrated graphics
 * chips seen in lag reports (bug report WF36XY45: "AMD Radeon(TM) Graphics", 46 FPS). A chip that is
 * not recognised counts as strong, because a wrong "strong" is caught by the frame-rate check within
 * a minute while a wrong "weak" costs the player their distant terrain until they climb back.</p>
 *
 * <p>No Minecraft or Distant Horizons types, so it is unit tested on a bare JVM.</p>
 */
public final class DhHardwareGuess {

    /** Game memory below this counts as weak: Distant Horizons alone wants about a gigabyte of heap. */
    public static final long MIN_HEAP_BYTES = 3_900L * 1024 * 1024;
    /** Video memory below this counts as weak, where the driver reports it. */
    public static final long MIN_VIDEO_MEMORY_MB = 3_000L;
    /** {@link #isWeak}'s video memory argument when the driver does not report one. */
    public static final long VIDEO_MEMORY_UNKNOWN = -1L;

    /** "AMD Radeon(TM) Graphics" / "AMD Radeon Graphics": the unnumbered integrated Radeon. */
    private static final Pattern UNNUMBERED_RADEON = Pattern.compile("radeon(\\(tm\\))? graphics");
    private static final Pattern INTEL_INTEGRATED = Pattern.compile("intel.*(uhd|hd graphics|iris)");
    private static final Pattern SOFTWARE = Pattern.compile("llvmpipe|softpipe|swiftshader|basic render");

    private DhHardwareGuess() {}

    /** Why a machine counts as weak, for the log and the bug report line. */
    public enum Reason {
        NONE, INTEGRATED_GRAPHICS, LOW_GAME_MEMORY, LOW_VIDEO_MEMORY
    }

    public static boolean isWeak(String renderer, long maxHeapBytes, long videoMemoryMb) {
        return reason(renderer, maxHeapBytes, videoMemoryMb) != Reason.NONE;
    }

    public static Reason reason(String renderer, long maxHeapBytes, long videoMemoryMb) {
        if (isIntegrated(renderer)) return Reason.INTEGRATED_GRAPHICS;
        if (maxHeapBytes > 0 && maxHeapBytes < MIN_HEAP_BYTES) return Reason.LOW_GAME_MEMORY;
        if (videoMemoryMb > 0 && videoMemoryMb < MIN_VIDEO_MEMORY_MB) return Reason.LOW_VIDEO_MEMORY;
        return Reason.NONE;
    }

    /** Whether the OpenGL renderer name is one of the integrated chips this guess knows. */
    static boolean isIntegrated(String renderer) {
        if (renderer == null || renderer.isBlank()) return false;
        String name = renderer.toLowerCase(Locale.ROOT);
        if (SOFTWARE.matcher(name).find()) return true;
        if (name.contains("intel") && name.contains("arc")) return false;
        if (INTEL_INTEGRATED.matcher(name).find()) return true;
        if (UNNUMBERED_RADEON.matcher(name).find()) return true;
        // "Radeon Vega 8 Graphics" is integrated; "Radeon RX Vega 56" is a desktop card.
        return name.contains("vega") && !name.contains("rx vega");
    }
}

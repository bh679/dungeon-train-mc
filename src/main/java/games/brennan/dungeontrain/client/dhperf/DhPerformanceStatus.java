package games.brennan.dungeontrain.client.dhperf;

/**
 * What the Distant Horizons performance setting is doing right now, as one line for bug reports and
 * the debug command. Written by {@link DhPerformanceController}; holds no Distant Horizons types, so
 * anything may read it whether or not Distant Horizons is installed.
 */
public final class DhPerformanceStatus {

    private static volatile String line = "";
    private static volatile int step = -1;

    private DhPerformanceStatus() {}

    /** Empty when Distant Horizons is not installed or no world has been opened yet. */
    public static String line() {
        return line;
    }

    /** How far down the ladder Distant Horizons is, 0 for untouched; -1 before any world was opened. */
    public static int step() {
        return step;
    }

    static void step(int value) {
        step = value;
    }

    static void set(String value) {
        line = value == null ? "" : value;
    }

    /** {@code AUTO, step 2 of 4 (hardware guess: INTEGRATED_GRAPHICS)}. */
    static String format(DhPerformanceMode mode, DhPerformanceLadder.State state, String why) {
        String base = mode + ", step " + state.step() + " of 4" + (state.trial() ? ", trying a raise" : "");
        return why == null || why.isEmpty() ? base : base + " (" + why + ")";
    }
}

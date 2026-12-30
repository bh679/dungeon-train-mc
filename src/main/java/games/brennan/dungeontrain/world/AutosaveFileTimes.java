package games.brennan.dungeontrain.world;

/**
 * Where a periodic autosave's time outside the levels went: each kind of player file, the listeners that
 * write the chests kept outside the world, and the disk space check. {@link AutosaveStats} logs it.
 *
 * <p>Server thread only: the counters are plain fields.</p>
 */
public final class AutosaveFileTimes {

    public enum Step {
        PLAYER_FILE("player file"),
        LISTENERS("chests and other listeners"),
        STATS("stats"),
        ADVANCEMENTS("advancements"),
        DISK_CHECK("disk space check");

        private final String label;

        Step(String label) {
            this.label = label;
        }
    }

    private static final long[] NANOS = new long[Step.values().length];

    private AutosaveFileTimes() {}

    static void begin() {
        java.util.Arrays.fill(NANOS, 0L);
    }

    /** Adds the time since {@code startNanos} to {@code step}, inside the periodic autosave only. */
    public static void since(Step step, long startNanos) {
        if (AutosaveStats.inAutosave()) NANOS[step.ordinal()] += System.nanoTime() - startNanos;
    }

    static String line() {
        return format(NANOS, PlayerFileWriter.shared().lastWriteMs(), LowDiskCheck.shared().lastMs());
    }

    /** The background figures are the last finished ones, -1 when there is none yet. */
    static String format(long[] nanos, long lastFileMs, long lastCheckMs) {
        // Listeners run inside the player file's save.
        long[] own = nanos.clone();
        own[Step.PLAYER_FILE.ordinal()] = Math.max(0, own[Step.PLAYER_FILE.ordinal()] - own[Step.LISTENERS.ordinal()]);
        StringBuilder out = new StringBuilder("[DT-AutoSave] on the server thread:");
        for (Step step : Step.values()) {
            out.append(step.ordinal() == 0 ? " " : ", ").append(step.label).append(' ')
                .append(own[step.ordinal()] / 1_000_000L).append(" ms");
        }
        return out.append("; last in the background: player file ").append(ms(lastFileMs))
            .append(", disk space check ").append(ms(lastCheckMs)).toString();
    }

    private static String ms(long ms) {
        return ms < 0 ? "none" : ms + " ms";
    }
}

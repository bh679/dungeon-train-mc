package games.brennan.dungeontrain.client.live;

/**
 * When a stream whose upload stays too slow tries another way to storage, and whether it stays there. Pure, so
 * the rules are unit-tested; {@link LiveRoutePicker} does the moving.
 *
 * <p>{@link LiveRoutePicker} on its own only leaves a route that fails. One that works but is slow (a far or
 * congested path to Cloudflare) would hold a stream at the lowest quality for good. So, once a stream: when the
 * upload is still nearly full after the quality came down, the next segments go by the first fallback route, and
 * the stream stays on it only if that measured at least {@value #KEEP_SPEEDUP} times the speed.</p>
 */
public final class LiveRouteTrial {

    static final double KEEP_SPEEDUP = 1.5;
    static final int MIN_SAMPLES = 3;
    static final int MIN_STREAM_SECONDS = 12;
    /** A test that has not measured enough by now (segments failing or skipped) ends. */
    static final long MAX_MS = 120_000;

    /** What to do now: nothing, start the test, stay on the tested route, or go back. */
    public enum Step { NONE, START, KEEP, BACK }

    private enum Phase { WAITING, RUNNING, DONE }

    private final int segmentSeconds;
    private Phase phase = Phase.WAITING;
    private int beforeKbps;
    private long startedAtMs;

    public LiveRouteTrial(int segmentSeconds) {
        this.segmentSeconds = Math.max(1, segmentSeconds);
    }

    /** Quality changes wait while this is true. */
    public boolean running() {
        return phase == Phase.RUNNING;
    }

    /** The speed the old route measured, kbit/s; 0 when nothing got through on it. */
    public int beforeKbps() {
        return beforeKbps;
    }

    /**
     * The next step. {@code lowered}: the stream is below its full quality; {@code settled}: that quality has had
     * its cooldown; {@code available}: there is a route to try; {@code stillThere}: the test's route has not
     * failed and been left meanwhile.
     */
    public Step step(LiveUploadHealth.Snapshot health, boolean lowered, boolean settled, boolean available,
                     boolean stillThere, long nowMs) {
        if (phase == Phase.WAITING) {
            if (!lowered || !settled || !available || !LiveQualityGovernor.saturated(health)) return Step.NONE;
            phase = Phase.RUNNING;
            beforeKbps = health.throughputKbps();
            startedAtMs = nowMs;
            return Step.START;
        }
        if (phase == Phase.DONE) return Step.NONE;
        boolean measured = health.samples() >= MIN_SAMPLES && health.samples() * segmentSeconds >= MIN_STREAM_SECONDS;
        if (stillThere && !measured && nowMs - startedAtMs < MAX_MS) return Step.NONE;
        phase = Phase.DONE;
        return stillThere && measured && faster(health) ? Step.KEEP : Step.BACK;
    }

    private boolean faster(LiveUploadHealth.Snapshot health) {
        // Nothing got through before: any route that keeps up is better.
        if (beforeKbps <= 0) return health.throughputKbps() > 0 && health.utilisation() <= LiveQualityGovernor.DOWN_UTILISATION;
        return health.throughputKbps() >= KEEP_SPEEDUP * beforeKbps;
    }
}

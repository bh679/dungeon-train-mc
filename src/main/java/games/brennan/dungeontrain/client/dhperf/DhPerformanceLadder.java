package games.brennan.dungeontrain.client.dhperf;

/**
 * The pure decision behind {@link DhPerformanceMode#AUTO}: given where Distant Horizons stands now and
 * one measured window of play, where should it stand next?
 *
 * <p>The player sees one ladder of steps ({@link State#step()}):</p>
 * <ol start="0">
 *   <li>Distant Horizons as the player has it.</li>
 *   <li>Lower detail, half the draw distance.</li>
 *   <li>Lowest detail, shortest draw distance, half the worker threads.</li>
 *   <li>No new distant terrain is built.</li>
 *   <li>Nothing distant is drawn.</li>
 * </ol>
 *
 * <p>A low frame rate walks 1, 2, 4: building costs the server, not the picture, so step 3 would not
 * help. A low tick rate walks 2, 3 and never stops the drawing, which costs the server nothing. So the
 * state is three separate things (quality, building, drawing) and the step is how the player reads it.</p>
 *
 * <p><b>Climbing back.</b> Only quality climbs, one level per comfortable window, and never back to a
 * level a measurement already failed ({@link State#failedQuality()}). That keeps a machine from
 * swinging between two levels, each swing costing a rebuild of Distant Horizons' distant terrain.
 * A climb is a trial ({@link State#trial()}): the next window must be comfortable too, or the machine
 * goes back down and the tried level counts as failed. So a machine only keeps a raise it runs at the
 * high bar, and never settles on a higher level at a middling frame rate. Both the climb and its trial
 * are judged only on windows spent wholly on the train ({@link Sample#onTrain()}): a dimensional
 * carriage or the ground beside the track draws a different scene, and says nothing about what the
 * train ride can afford. Lowering is not held back by where the player stands.
 * Building and drawing are only ever switched off by a measurement, so they stay off until the player
 * picks Auto again, which starts fresh.</p>
 *
 * <p>No Minecraft or Distant Horizons types, so it is unit tested on a bare JVM.</p>
 */
public final class DhPerformanceLadder {

    /** Quality levels: 0 = the player's own settings, {@value #MAX_QUALITY_LEVEL} = the lowest. */
    public static final int MAX_QUALITY_LEVEL = 2;

    /** A median frame rate under this is too slow. */
    public static final double LOW_FPS = 30.0;
    /** A median frame rate at or over this has room to climb. */
    public static final double HIGH_FPS = 60.0;
    /** An average server tick over this many milliseconds is too slow (a tick has 50). */
    public static final double LOW_TICK_MS = 45.0;
    /** A frame-rate cap this close to a threshold moves the threshold under it. */
    static final double LOW_FPS_OF_CAP = 0.8;
    static final double HIGH_FPS_OF_CAP = 0.92;
    /** A slow server must stay slow for this many windows in a row before Distant Horizons answers for it. */
    public static final int LOW_TICK_WINDOWS = 2;

    private DhPerformanceLadder() {}

    /**
     * Where Distant Horizons stands.
     *
     * @param quality       0 to {@link #MAX_QUALITY_LEVEL}
     * @param building      whether it may build new distant terrain
     * @param drawing       whether it may draw
     * @param failedQuality the highest-quality level a measurement found too slow (so climbing stops
     *                      one above it), or -1 when none has failed
     * @param trial         whether this quality was just climbed to and the next window decides if it
     *                      is kept
     */
    public record State(int quality, boolean building, boolean drawing, int failedQuality, boolean trial) {

        public static final State UNTOUCHED = new State(0, true, true, -1);
        /** Where a machine the hardware guess calls weak starts. */
        public static final State WEAK_START = new State(MAX_QUALITY_LEVEL, true, true, -1);
        /** {@link DhPerformanceMode#OFF}. */
        public static final State ALL_OFF = new State(MAX_QUALITY_LEVEL, false, false, -1);

        public State {
            quality = Math.max(0, Math.min(MAX_QUALITY_LEVEL, quality));
            failedQuality = Math.max(-1, Math.min(MAX_QUALITY_LEVEL, failedQuality));
        }

        /** A settled state: not on trial. */
        public State(int quality, boolean building, boolean drawing, int failedQuality) {
            this(quality, building, drawing, failedQuality, false);
        }

        /** The step the player reads: 0 untouched, 4 nothing drawn. */
        public int step() {
            if (!drawing) return 4;
            if (!building) return 3;
            return quality;
        }

        public boolean lowered() {
            return step() > 0;
        }

        /** {@code quality,building,drawing,failedQuality,trial}, for the settings file. */
        public String encode() {
            return quality + "," + (building ? 1 : 0) + "," + (drawing ? 1 : 0) + "," + failedQuality
                + "," + (trial ? 1 : 0);
        }

        /** Reads {@link #encode()}; null when the text is not one. */
        public static State decode(String text) {
            if (text == null) return null;
            String[] parts = text.trim().split(",");
            // Four parts is the text saved before trials existed: a settled state.
            if (parts.length != 4 && parts.length != 5) return null;
            try {
                return new State(Integer.parseInt(parts[0]), !"0".equals(parts[1]), !"0".equals(parts[2]),
                    Integer.parseInt(parts[3]), parts.length == 5 && "1".equals(parts[4]));
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    /**
     * One window of real play.
     *
     * @param medianFps      the median frame rate
     * @param fpsCap         the most this client can show (its frame-rate limit, or the display's
     *                       refresh rate under vsync); 0 or less when there is no cap
     * @param avgTickMs      the server's average tick, or a negative number when this client does not
     *                       run the server (a multiplayer guest)
     * @param slowTickWindows how many windows in a row, this one included, had a slow tick
     * @param onTrain        whether the player spent the whole window on the train itself, not in a
     *                       dimensional carriage and not off the train
     */
    public record Sample(double medianFps, double fpsCap, double avgTickMs, int slowTickWindows, boolean onTrain) {

        /** A window spent on the train. */
        public Sample(double medianFps, double fpsCap, double avgTickMs, int slowTickWindows) {
            this(medianFps, fpsCap, avgTickMs, slowTickWindows, true);
        }

        public Sample withOnTrain(boolean value) {
            return new Sample(medianFps, fpsCap, avgTickMs, slowTickWindows, value);
        }
    }

    public static boolean lowFps(Sample s) {
        return s.medianFps() > 0 && s.medianFps() < lowFpsBar(s.fpsCap());
    }

    public static boolean highFps(Sample s) {
        return s.medianFps() >= highFpsBar(s.fpsCap());
    }

    public static boolean slowTick(double avgTickMs) {
        return avgTickMs > LOW_TICK_MS;
    }

    /** A player capped at 30 FPS is not lagging at 29: the bar sits under the cap. */
    static double lowFpsBar(double cap) {
        return cap > 0 ? Math.min(LOW_FPS, cap * LOW_FPS_OF_CAP) : LOW_FPS;
    }

    /** A player on a 60 Hz display never reads "over 60": the bar sits just under the cap. */
    static double highFpsBar(double cap) {
        return cap > 0 ? Math.min(HIGH_FPS, cap) * HIGH_FPS_OF_CAP : HIGH_FPS;
    }

    /** The state to move to after {@code sample}; the same state when nothing should change. */
    public static State next(State now, Sample sample) {
        boolean lowFps = lowFps(sample);
        boolean lowTick = slowTick(sample.avgTickMs()) && sample.slowTickWindows() >= LOW_TICK_WINDOWS;

        if (lowFps) {
            if (!now.drawing()) return now;
            int failed = Math.max(now.failedQuality(), now.quality());
            if (now.quality() < MAX_QUALITY_LEVEL) {
                return new State(now.quality() + 1, now.building(), true, failed);
            }
            return new State(now.quality(), now.building(), false, failed);
        }
        if (lowTick) {
            if (now.quality() < MAX_QUALITY_LEVEL) {
                // Straight to the lowest quality: its halved worker threads are what the server feels.
                return new State(MAX_QUALITY_LEVEL, now.building(), now.drawing(),
                    Math.max(now.failedQuality(), MAX_QUALITY_LEVEL - 1));
            }
            return now.building() ? new State(now.quality(), false, now.drawing(), now.failedQuality()) : now;
        }
        // Raising, and judging a raise, wait for a window on the train; a trial stays open meanwhile.
        if (!sample.onTrain()) return now;
        boolean comfortable = highFps(sample) && !slowTick(sample.avgTickMs());
        if (now.trial() && !comfortable) {
            // The raise did not hold the high bar: back down, and never try that level again.
            return new State(now.quality() + 1, now.building(), now.drawing(),
                Math.max(now.failedQuality(), now.quality()));
        }
        if (comfortable && now.drawing() && now.building() && now.quality() - 1 > now.failedQuality()) {
            return new State(now.quality() - 1, true, true, now.failedQuality(), true);
        }
        // A trial that held with nowhere higher to go is kept.
        return now.trial()
            ? new State(now.quality(), now.building(), now.drawing(), now.failedQuality())
            : now;
    }
}

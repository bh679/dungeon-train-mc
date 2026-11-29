package games.brennan.dungeontrain.client.enginestar;

/**
 * An Engine Star coming up out of its window as it appears: The Engine rises from the window's top to eye
 * height, trailing the gold line, then the perk stars bloom out from it to their places and fade in. Pure
 * timing; {@link EngineStarRenderer} plays it and {@link EngineStarScene} places the stars by it.
 */
public final class EngineStarRise {

    /** The Engine has risen to eye height by this long after the star appears, ms. */
    static final long RISE_MS = 600;
    /** The stars start spreading out this long after it appears (while The Engine is still rising), ms. */
    static final long BLOOM_FROM_MS = 400;
    /** All of it done: stars in place, names shown, pickable again. */
    static final long TOTAL_MS = 1600;
    /** Plays only for a star first seen within this long of loading... */
    static final long FIRST_SEEN_MS = 500;
    /** ...and within this many blocks: one just put in front of the player, not a far chunk loading in. */
    static final double NEAR = 16.0;
    /** Turns the cluster whirls through as it spreads out, fast at first and slowing into its place. */
    static final double BLOOM_TURNS = 1.5;

    /** A star that shows at once, as it is. */
    public static final EngineStarRise SETTLED = new EngineStarRise(1.0, 1.0, true);

    public final double rise;
    public final double bloom;
    public final boolean settled;

    private EngineStarRise(double rise, double bloom, boolean settled) {
        this.rise = rise;
        this.bloom = bloom;
        this.settled = settled;
    }

    /** Where the rise stands {@code ageMs} after the star appeared. */
    public static EngineStarRise at(long ageMs) {
        if (ageMs >= TOTAL_MS) return SETTLED;
        double rise = easeOut(clamp(ageMs / (double) RISE_MS));
        double bloom = easeOut(clamp((ageMs - BLOOM_FROM_MS) / (double) (TOTAL_MS - BLOOM_FROM_MS)));
        return new EngineStarRise(rise, bloom, false);
    }

    /**
     * Extra turn (radians) on top of the cluster's own slow spin: a whirl that is fastest as the stars burst out
     * and comes to rest as they reach their places, ending at nothing, so the drift goes on with no jump.
     */
    public double spin() {
        return settled ? 0.0 : -BLOOM_TURNS * 2.0 * Math.PI * (1.0 - bloom);
    }

    /** Whether a star first seen {@code sinceLoadedMs} after it loaded, {@code distance} blocks off, rises. */
    public static boolean plays(long sinceLoadedMs, double distance) {
        return sinceLoadedMs >= 0 && sinceLoadedMs <= FIRST_SEEN_MS && distance <= NEAR;
    }

    static double easeOut(double t) {
        double u = 1.0 - t;
        return 1.0 - u * u * u;
    }

    private static double clamp(double t) {
        return Math.max(0.0, Math.min(1.0, t));
    }
}

package games.brennan.dungeontrain.difficulty;

/**
 * How common a deep-run mob ability is: the one curve building ({@link BlockPlacers}), cobweb traps
 * ({@link WebTrappers}), blocking exits and ender pearls ({@link PearlThrowers}) share, each from its own level.
 */
final class AbilityCurve {

    /** Share of mobs with the ability at its first level. */
    static final double FIRST_SHARE = 0.05;
    /** Share gained every level: 4 points per 50. */
    static final double SHARE_PER_LEVEL = 0.04 / 50.0;
    /** Never more than this. */
    static final double MAX_SHARE = 0.50;

    private AbilityCurve() {}

    /** Share of mobs at {@code level} with an ability that starts at {@code startLevel}: 0 to {@link #MAX_SHARE}. */
    static double share(int level, int startLevel) {
        if (level < startLevel) return 0.0;
        return Math.min(MAX_SHARE, FIRST_SHARE + SHARE_PER_LEVEL * (level - startLevel));
    }

    /** Evenly from 0 at {@code startLevel} to 1 at {@code fullLevel}. */
    static double ramp(int level, int startLevel, int fullLevel) {
        return Math.clamp((double) (level - startLevel) / (fullLevel - startLevel), 0.0, 1.0);
    }
}

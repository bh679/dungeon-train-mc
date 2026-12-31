package games.brennan.dungeontrain.difficulty;

/**
 * How common a deep-run mob ability is: the one curve building ({@link BlockPlacers}), cobweb traps
 * ({@link WebTrappers}), blocking exits and ender pearls ({@link PearlThrowers}) share, each from its own level.
 */
final class AbilityCurve {

    /** Share of mobs with the ability at its first level. */
    static final double FIRST_SHARE = 0.10;
    /** Share gained every level: 5 points per 50. */
    static final double SHARE_PER_LEVEL = 0.05 / 50.0;
    /** Never more than this. */
    static final double MAX_SHARE = 0.50;

    private AbilityCurve() {}

    /** Share of mobs at {@code level} with an ability that starts at {@code startLevel}: 0 to {@link #MAX_SHARE}. */
    static double share(int level, int startLevel) {
        if (level < startLevel) return 0.0;
        return Math.min(MAX_SHARE, FIRST_SHARE + SHARE_PER_LEVEL * (level - startLevel));
    }
}

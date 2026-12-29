package games.brennan.dungeontrain.trainperks;

import games.brennan.dungeontrain.config.DungeonTrainConfig;

/**
 * How many perk points a player who walked from the start of the train to a Diff-Level would have passed in
 * cosmic apples, on average. Counts what {@link CosmicAppleDrops} drops on the way: one group in
 * {@link CosmicAppleDrops#EVERY}, never fewer than {@link CosmicAppleDrops#MIN_PER_LEVEL} a level, each worth
 * its average for the depth it lies at. The apples that come with time ({@link TimedPotApple}) are left out.
 *
 * <p>Goes by the level alone. An admin's head start ({@code /dungeontrain difficulty}) is ignored, so a world set to
 * a level has the mobs of that level, as it does for their gear.</p>
 */
final class LikelyApples {

    /** Points each apple tier is worth when eaten. */
    static final int COSMIC_POINTS = 1;
    static final int BITE_POINTS = 5;
    static final int CORE_POINTS = 10;
    /** Levels counted at most: far past any real run, it bounds the work after an admin sets a huge level. */
    static final int MAX_LEVEL = 1000;

    private LikelyApples() {}

    /** Average points on the way to {@code diffLevel}, that level included, with the live train settings. */
    static double pointsBy(int diffLevel) {
        return pointsBy(diffLevel, DungeonTrainConfig.getCarriagesPerTier(),
            DungeonTrainConfig.getProgressionLevelDelay(), DungeonTrainConfig.getGroupSize());
    }

    /** Pure {@link #pointsBy(int)}. */
    static double pointsBy(int diffLevel, int carriagesPerTier, int delay, int groupSize) {
        double sum = 0;
        for (int level = 0; level <= Math.min(diffLevel, MAX_LEVEL); level++) {
            sum += applesAt(level, carriagesPerTier, delay, groupSize) * averagePoints(level);
        }
        return sum;
    }

    /** Average apples lying at one level; 0 when the level is too short to hold a group. */
    private static double applesAt(int level, int carriagesPerTier, int delay, int groupSize) {
        long[] range = CosmicAppleDrops.levelGroups(level, false, carriagesPerTier, delay, 0, groupSize);
        if (range == null) return 0;
        long groups = range[1] - range[0] + 1;
        double floor = Math.min(CosmicAppleDrops.MIN_PER_LEVEL, groups);
        return Math.max(floor, (double) groups / CosmicAppleDrops.EVERY);
    }

    /** What one apple found at {@code level} is worth on average. */
    static double averagePoints(int level) {
        double bite = (double) CosmicAppleDrops.biteChance(level) / CosmicAppleDrops.ROLL_RANGE;
        double core = (double) CosmicAppleDrops.coreChance(level) / CosmicAppleDrops.ROLL_RANGE;
        return COSMIC_POINTS * (1 - bite - core) + BITE_POINTS * bite + CORE_POINTS * core;
    }
}

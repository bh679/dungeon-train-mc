package games.brennan.dungeontrain.difficulty;

import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Mob;

/** Which deep-run mobs throw ender pearls, to reach a player or get back on the train ({@code combat.MobPearlGoal}), and how many they have. */
public final class PearlThrowers {

    /** First Diff-Level at which a mob may have pearls. */
    public static final int START_LEVEL = 500;
    /** Most pearls a mob may have at {@link #START_LEVEL}. */
    static final int FIRST_MAX_PEARLS = 2;
    /** Levels for one more pearl at most. */
    static final int LEVELS_PER_PEARL = 100;
    /** Most pearls any mob has. */
    static final int MAX_PEARLS = 8;
    /** Persistent-data key holding the pearls a mob has left; absent = it never throws any. */
    public static final String PEARLS_KEY = "dungeontrain_pearls_to_throw";

    private PearlThrowers() {}

    static double chance(int level) {
        return AbilityCurve.share(level, START_LEVEL);
    }

    /** Most pearls a mob may have at {@code level}; each gets a random number from 1 up to it. */
    static int maxPearls(int level) {
        return level < START_LEVEL ? 0
                : Math.min(MAX_PEARLS, FIRST_MAX_PEARLS + (level - START_LEVEL) / LEVELS_PER_PEARL);
    }

    static boolean roll(Mob mob, int level, RandomSource rng) {
        if (level < START_LEVEL || rng.nextDouble() >= chance(level)) return false;
        mob.getPersistentData().putInt(PEARLS_KEY, 1 + rng.nextInt(maxPearls(level)));
        return true;
    }

    /** Pearls {@code mob} may still throw. */
    public static int pearlsLeft(Mob mob) {
        return mob.getPersistentData().getInt(PEARLS_KEY);
    }

    /** One pearl thrown. */
    public static void usePearl(Mob mob) {
        mob.getPersistentData().putInt(PEARLS_KEY, Math.max(0, pearlsLeft(mob) - 1));
    }
}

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
    /** Most pearls any mob has: two stacks. */
    static final int MAX_PEARLS = 32;
    /** Pearls only get a mob back on the train up to this Diff-Level; past it, some also throw them to reach a player. */
    static final int CLOSE_IN_START_LEVEL = 600;
    /** Diff-Level from which every mob with pearls does both. */
    static final int CLOSE_IN_FULL_LEVEL = 1100;
    /** Persistent-data key holding the pearls a mob has left; absent = it never throws any. */
    public static final String PEARLS_KEY = "dungeontrain_pearls_to_throw";
    /** Persistent-data key marking a mob that also throws them to reach a player. */
    public static final String CLOSE_IN_KEY = "dungeontrain_pearls_close_in";

    private PearlThrowers() {}

    static double chance(int level) {
        return AbilityCurve.share(level, START_LEVEL);
    }

    /** Share of mobs with pearls that also throw them to reach a player. */
    static double closeInShare(int level) {
        return AbilityCurve.ramp(level, CLOSE_IN_START_LEVEL, CLOSE_IN_FULL_LEVEL);
    }

    /** Most pearls a mob may have at {@code level}; each gets a random number from 1 up to it. */
    static int maxPearls(int level) {
        return level < START_LEVEL ? 0
                : Math.min(MAX_PEARLS, FIRST_MAX_PEARLS + (level - START_LEVEL) / LEVELS_PER_PEARL);
    }

    static boolean roll(Mob mob, int level, RandomSource rng) {
        if (level < START_LEVEL || rng.nextDouble() >= chance(level)) return false;
        mob.getPersistentData().putInt(PEARLS_KEY, 1 + rng.nextInt(maxPearls(level)));
        if (rng.nextDouble() < closeInShare(level)) mob.getPersistentData().putBoolean(CLOSE_IN_KEY, true);
        return true;
    }

    /** Whether {@code mob} throws pearls to reach a player, not only to get back on the train. */
    public static boolean closesIn(Mob mob) {
        return mob.getPersistentData().getBoolean(CLOSE_IN_KEY);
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

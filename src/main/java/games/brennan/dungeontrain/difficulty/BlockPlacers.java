package games.brennan.dungeontrain.difficulty;

import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Mob;

/**
 * Which deep-run mobs can place blocks, to reach their target ({@code combat.MobBuildGoal}) and, for some of
 * them, to shut a player's way out ({@code combat.MobBlockExitGoal}).
 *
 * <p>Builders are slow: one that gets Speed gets the least of it any mob does at its level
 * ({@link DifficultyApplier}). They are picked before their effects roll, so that never makes them rarer.</p>
 */
public final class BlockPlacers {

    /** First Diff-Level at which a mob may place blocks. */
    public static final int START_LEVEL = 200;
    /** First Diff-Level at which a builder may block exits. */
    public static final int EXIT_START_LEVEL = 400;
    /** Blocks a builder carries, for its whole life. */
    public static final int BLOCKS = 16;
    /** Persistent-data key holding the blocks a builder has left; absent = it never places any. */
    public static final String BLOCKS_KEY = "dungeontrain_blocks_to_place";
    /** Persistent-data key marking a builder that also blocks exits. */
    public static final String EXITS_KEY = "dungeontrain_blocks_exits";

    private BlockPlacers() {}

    /** Share of mobs that can place blocks at {@code level}. */
    static double chance(int level) {
        return AbilityCurve.share(level, START_LEVEL);
    }

    /** Chance that a builder also blocks exits, so that {@link AbilityCurve#share} of <em>all</em> mobs do. */
    static double exitChanceForBuilder(int level) {
        double builders = chance(level);
        return builders <= 0.0 ? 0.0 : Math.min(1.0, AbilityCurve.share(level, EXIT_START_LEVEL) / builders);
    }

    /** Rolls both abilities for {@code mob}, and records its blocks and their kind ({@link BuilderBlocks}) if it wins. */
    static boolean roll(Mob mob, int level, RandomSource rng) {
        if (level < START_LEVEL || rng.nextDouble() >= chance(level)) return false;
        mob.getPersistentData().putInt(BLOCKS_KEY, BLOCKS);
        BuilderBlocks.roll(mob, level, rng);
        if (rng.nextDouble() < exitChanceForBuilder(level)) mob.getPersistentData().putBoolean(EXITS_KEY, true);
        return true;
    }

    /** Whether {@code mob} blocks exits. */
    public static boolean blocksExits(Mob mob) {
        return mob.getPersistentData().getBoolean(EXITS_KEY);
    }

    /** Blocks {@code mob} may still place. */
    public static int blocksLeft(Mob mob) {
        return mob.getPersistentData().getInt(BLOCKS_KEY);
    }

    /** One block placed. */
    public static void useBlock(Mob mob) {
        mob.getPersistentData().putInt(BLOCKS_KEY, Math.max(0, blocksLeft(mob) - 1));
    }

    /** One block taken back. */
    public static void returnBlock(Mob mob) {
        mob.getPersistentData().putInt(BLOCKS_KEY, Math.min(BLOCKS, blocksLeft(mob) + 1));
    }
}

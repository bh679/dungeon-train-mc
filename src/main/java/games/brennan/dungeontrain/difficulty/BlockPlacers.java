package games.brennan.dungeontrain.difficulty;

import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;

/**
 * Which deep-run mobs can place blocks to reach their target ({@code combat.MobBuildGoal}): slower ones, and
 * more often those with few effects.
 *
 * <p>From {@link #START_LEVEL} a mob with no Speed may roll the ability, and every {@link #LEVELS_PER_SPEED}
 * levels one more level of Speed is let in. {@link ProceduralTiers} raises the least Speed a mob gets every 150
 * levels, so the limit here always climbs faster and the share of builders never reaches zero.</p>
 *
 * <p>Levels are effect levels (difficulty less {@link MobEffectOffsets}), like the effects being judged.</p>
 */
public final class BlockPlacers {

    /** First effect level at which a mob may place blocks. */
    public static final int START_LEVEL = 250;
    /** Levels for one more level of Speed to be allowed. */
    static final int LEVELS_PER_SPEED = 100;
    /** Chance at {@link #START_LEVEL} for a mob with no effects. */
    static final double START_CHANCE = 0.10;
    /** Chance gained every 100 levels. */
    static final double CHANCE_PER_100_LEVELS = 0.30;
    /** Part of the chance each effect takes away. */
    static final double LOST_PER_EFFECT = 0.05;
    /** Blocks a builder carries, for its whole life. */
    public static final int BLOCKS = 16;
    /** Persistent-data key holding the blocks a builder has left; absent = it never places any. */
    public static final String BLOCKS_KEY = "dungeontrain_blocks_to_place";

    private BlockPlacers() {}

    /** Highest Speed level (0 = none) a builder may have at {@code level}; -1 before {@link #START_LEVEL}. */
    static int maxSpeedLevel(int level) {
        return level < START_LEVEL ? -1 : (level - START_LEVEL) / LEVELS_PER_SPEED;
    }

    /**
     * Chance that a mob can place blocks.
     *
     * @param speedLevel its Speed as shown to players: 0 for none, 1 for Speed I
     * @param effects    how many effects it has, Speed included
     */
    static double chance(int level, int speedLevel, int effects) {
        if (speedLevel > maxSpeedLevel(level)) return 0.0;
        double base = START_CHANCE + CHANCE_PER_100_LEVELS * (level - START_LEVEL) / 100.0;
        return Math.clamp(base * (1.0 - LOST_PER_EFFECT * effects), 0.0, 1.0);
    }

    /** Rolls the ability for a mob whose effects have landed, and records its blocks if it wins. */
    static boolean roll(Mob mob, int effectLevel, RandomSource rng) {
        if (effectLevel < START_LEVEL) return false;
        MobEffectInstance speed = mob.getEffect(MobEffects.MOVEMENT_SPEED);
        int speedLevel = speed == null ? 0 : speed.getAmplifier() + 1;
        if (rng.nextDouble() >= chance(effectLevel, speedLevel, mob.getActiveEffects().size())) return false;
        mob.getPersistentData().putInt(BLOCKS_KEY, BLOCKS);
        return true;
    }

    /** Blocks {@code mob} may still place. */
    public static int blocksLeft(Mob mob) {
        return mob.getPersistentData().getInt(BLOCKS_KEY);
    }

    /** One block placed. */
    public static void useBlock(Mob mob) {
        mob.getPersistentData().putInt(BLOCKS_KEY, Math.max(0, blocksLeft(mob) - 1));
    }
}

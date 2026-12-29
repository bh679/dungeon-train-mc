package games.brennan.dungeontrain.difficulty;

/**
 * Soft caps for potion effects deep-train mobs roll far past vanilla's levels. Two top out in
 * vanilla: Resistance V+ blocks every hit and Regeneration VI+ heals every tick. Levels I-IV are
 * vanilla for both; from level V up they follow a curve that improves by less each level.
 *
 * <p>Resistance never reaches its limit, for every entity ({@code event.ResistanceSoftCapEvents}).
 * Regeneration ({@code mixin.RegenerationSoftCapMixin}) climbs slowly without a ceiling on mobs, and
 * towards a ceiling on players, whose Brewmaster potions go past IV.</p>
 *
 * <p>Speed has no limit to hit, but a mob's ground speed grows with the square of its speed stat, so
 * vanilla's +20% per level reaches 5 times a player's sprint at Speed XIII. From level V up a mob's
 * Speed climbs by less each level, without a ceiling ({@code mixin.MobSpeedSoftCapMixin}). Players
 * keep vanilla Speed: the Brewmaster perk brews their own potions past IV.</p>
 */
public final class EffectSoftCaps {

    /** First amplifier (level V) that leaves the vanilla curve. */
    public static final int SOFT_CAP_FROM_AMPLIFIER = 4;

    /** Fraction of damage vanilla Resistance IV lets through; the soft curve starts here. */
    private static final double RESISTANCE_IV_DAMAGE_TAKEN = 0.8;

    /** Healing rate a player's soft Regeneration curve approaches but never reaches. */
    public static final double PLAYER_REGEN_CEILING_HP_PER_SEC = 10.0;

    /** Vanilla Regeneration IV heals 1 HP every {@code 50 >> 3} = 6 ticks: 3.33 HP/s. */
    private static final double REGEN_IV_HP_PER_SEC = 20.0 / 6.0;

    private static final double TICKS_PER_SECOND = 20.0;

    /** An entity ignores another equal hit for this many ticks. */
    private static final int MIN_TICKS_BETWEEN_HITS = 10;

    /** Level IV: vanilla Regeneration's first pace (every 6 ticks) faster than hits can land. */
    private static final int FIRST_LUMPED_AMPLIFIER = 3;

    /** HP per second a mob's soft Regeneration curve adds each time the level doubles past IV. */
    private static final double MOB_REGEN_HP_PER_DOUBLING = 1.8;

    /** Vanilla Speed's stat bonus per level (its modifier amount, a float in vanilla). */
    static final double SPEED_BONUS_PER_LEVEL = 0.2F;

    /** Stat bonus a mob's soft Speed curve adds each time the Speed level doubles past IV. */
    private static final double SPEED_BONUS_PER_DOUBLING = 0.4;

    private EffectSoftCaps() {}

    /** True when {@code amplifier} uses a soft curve instead of vanilla's. */
    public static boolean isSoftCapped(int amplifier) {
        return amplifier >= SOFT_CAP_FROM_AMPLIFIER;
    }

    /**
     * Fraction of incoming damage a Resistance {@code amplifier} lets through: 0.8 / level, so
     * level IV's 20% continues as V 16%, X 8%, XX 4%, and never reaches 0.
     */
    public static double resistanceDamageFraction(int amplifier) {
        int level = amplifier + 1;
        return RESISTANCE_IV_DAMAGE_TAKEN / level;
    }

    /**
     * HP per second a Regeneration {@code amplifier} (level IV up) heals a mob: 3.33 + 1.8 * log2(level / 4),
     * so V 3.9, XI 6.0, XXXIX 9.2. Keeps rising, always by less.
     */
    public static double mobRegenHealPerSecond(int amplifier) {
        return REGEN_IV_HP_PER_SEC + MOB_REGEN_HP_PER_DOUBLING * doublingsPastFour(amplifier);
    }

    /**
     * HP Regeneration {@code amplifier} heals on {@code tick}: vanilla's 1 HP every
     * {@code 50 >> amplifier} ticks up to IV, then a twentieth of the soft curve's rate every tick.
     */
    public static float regenHealOnTick(int tick, int amplifier, boolean player) {
        if (isSoftCapped(amplifier)) return (float) (softRegenPerSecond(amplifier, player) / TICKS_PER_SECOND);
        return tick % (50 >> amplifier) == 0 ? 1.0F : 0.0F;
    }

    /**
     * HP Degeneration {@code amplifier} takes from the living on {@code tick}: {@link #regenHealOnTick}'s
     * total, in hits at least {@link #MIN_TICKS_BETWEEN_HITS} apart, since closer ones would be ignored.
     */
    public static float degenerationDamageOnTick(int tick, int amplifier, boolean player) {
        if (amplifier < FIRST_LUMPED_AMPLIFIER) return regenHealOnTick(tick, amplifier, player);
        if (tick % MIN_TICKS_BETWEEN_HITS != 0) return 0.0F;
        double perSecond = isSoftCapped(amplifier) ? softRegenPerSecond(amplifier, player) : REGEN_IV_HP_PER_SEC;
        return (float) (perSecond * MIN_TICKS_BETWEEN_HITS / TICKS_PER_SECOND);
    }

    private static double softRegenPerSecond(int amplifier, boolean player) {
        return player ? playerRegenHealPerSecond(amplifier) : mobRegenHealPerSecond(amplifier);
    }

    /**
     * HP per second a Regeneration {@code amplifier} (level IV up) heals a player: rises from level IV's 3.33
     * towards {@link #PLAYER_REGEN_CEILING_HP_PER_SEC} as 10 - 6.67 * 4 / level (V 4.7, X 7.3, XX 8.7).
     */
    public static double playerRegenHealPerSecond(int amplifier) {
        int level = amplifier + 1;
        double gap = PLAYER_REGEN_CEILING_HP_PER_SEC - REGEN_IV_HP_PER_SEC;
        return PLAYER_REGEN_CEILING_HP_PER_SEC - gap * SOFT_CAP_FROM_AMPLIFIER / level;
    }

    /**
     * Share a Speed {@code amplifier} adds to a mob's speed stat: vanilla's 0.2 per level up to IV, then
     * 0.8 + 0.4 * log2(level / 4), so V 0.93, XIII 1.48, XL 2.13. Keeps rising, always by less.
     */
    public static double mobSpeedBonus(int amplifier) {
        if (!isSoftCapped(amplifier)) return SPEED_BONUS_PER_LEVEL * (amplifier + 1);
        return SPEED_BONUS_PER_LEVEL * SOFT_CAP_FROM_AMPLIFIER
                + SPEED_BONUS_PER_DOUBLING * doublingsPastFour(amplifier);
    }

    /** How many times {@code amplifier}'s level has doubled since level IV: IV 0, VIII 1, XVI 2. */
    private static double doublingsPastFour(int amplifier) {
        return Math.log((amplifier + 1.0) / SOFT_CAP_FROM_AMPLIFIER) / Math.log(2.0);
    }
}

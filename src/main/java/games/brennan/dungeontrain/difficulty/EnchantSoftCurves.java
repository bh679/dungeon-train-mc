package games.brennan.dungeontrain.difficulty;

/**
 * Enchantment effects past their vanilla max that vanilla code, not enchantment data, would cap.
 * Each keeps improving forever or climbs toward a limit it never reaches, and joins vanilla at the
 * vanilla max, the same pattern as {@link EffectSoftCaps}. The data-driven ones (Swift Sneak, Depth
 * Strider, Thorns, Breach, Fire/Blast Protection, Quick Charge, Frost Walker) are overridden in
 * {@code data/minecraft/enchantment/} instead.
 *
 * <p>Used by {@code mixin.CombatRulesMagicAbsorbMixin} (protection), {@code mixin.FishingHookLureMixin}
 * (Lure) and {@code mixin.AbstractArrowFlameMixin} (Flame).</p>
 */
public final class EnchantSoftCurves {

    /** Vanilla's ceiling on total protection points (Protection, Feather Falling ...): 20 = 80% blocked. */
    public static final float VANILLA_PROTECTION_CAP = 20.0f;

    /** Vanilla's protection divisor: each point blocks 1/25 of the hit. */
    private static final float PROTECTION_DIVISOR = 25.0f;

    /** Share of a hit the vanilla cap lets through (20%); the soft curve starts here. */
    private static final float CAP_DAMAGE_TAKEN = 1.0f - VANILLA_PROTECTION_CAP / PROTECTION_DIVISOR;

    /** Lure III's wait reduction in ticks (15 s): vanilla up to here, scaled past it. */
    public static final int LURE_III_TICKS = 300;

    /** Seconds a burning arrow sets its target alight for in vanilla; Flame multiplies it per level. */
    public static final float FLAME_BURN_SECONDS = 5.0f;

    private EnchantSoftCurves() {}

    /**
     * Share of a hit that {@code points} of protection let through. Vanilla up to 20 points
     * ({@code 1 - points / 25}); past that {@code 0.2 * 20 / points}, the same shape as Resistance's
     * 0.8 / level: 25 points 16%, 40 points 10%, 80 points 5%, never 0.
     */
    public static float protectionDamageTaken(float points) {
        if (!(points > 0.0f)) return 1.0f;
        if (points <= VANILLA_PROTECTION_CAP) return 1.0f - points / PROTECTION_DIVISOR;
        return CAP_DAMAGE_TAKEN * VANILLA_PROTECTION_CAP / points;
    }

    /**
     * The wait (ticks) before a fish is lured, given vanilla's roll ({@code 100..600} ticks) and the
     * rod's lure reduction in ticks. Vanilla subtracts the reduction, so from Lure VI (600 ticks) the
     * wait is never above 0 and no fish ever bites. Up to Lure III this is vanilla; past it, the wait
     * left after Lure III is scaled by {@code 300 / lureTicks}: always shorter, never below one tick.
     * A result of 0 or less means "roll again", as in vanilla.
     */
    public static int lureWait(int roll, int lureTicks) {
        if (lureTicks <= LURE_III_TICKS) return roll - Math.max(0, lureTicks);
        int afterLureIII = roll - LURE_III_TICKS;
        if (afterLureIII <= 0) return afterLureIII;
        double scaled = (double) afterLureIII * LURE_III_TICKS / lureTicks;
        return Math.max(1, (int) Math.round(scaled));
    }

    /** Seconds an arrow fired from a Flame {@code level} bow sets its target alight for: 5 s per level. */
    public static float flameBurnSeconds(int level) {
        return FLAME_BURN_SECONDS * Math.max(1, level);
    }
}

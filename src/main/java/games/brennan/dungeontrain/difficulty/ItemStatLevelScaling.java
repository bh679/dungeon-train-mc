package games.brennan.dungeontrain.difficulty;

import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShieldItem;

/**
 * Difficulty-driven flat bonus added to an item's <em>primary</em> AIS stat (attack
 * damage for weapons, armor for armor pieces, Ranged Damage for bows and crossbows). The bonus grows linearly with the
 * carriage's {@link DifficultyProgression#tierForTravelled difficulty tier}:
 * {@code rate * tier}, where the rate is {@link #PER_LEVEL_AXE} for axes and
 * {@link #PER_LEVEL_DEFAULT} for everything else. Tier 0 (and below) yields no bonus.
 *
 * <p>This is DT's <em>policy</em> over the generic flat-bonus mechanism AIS exposes via
 * {@code StatsModifier.applyStats(stack, rng, primaryStatBonus)} — AIS itself stays
 * unaware of "levels" or "axes". The pure {@link #bonusFor(boolean, int)} carries the
 * math so it is unit-testable without a Minecraft bootstrap, mirroring
 * {@link DifficultyProgression#rawTier}.</p>
 */
public final class ItemStatLevelScaling {

    /** Flat primary-stat bonus per difficulty tier for a non-axe item. */
    static final double PER_LEVEL_DEFAULT = 0.10;

    /** Steeper per-tier bonus for axes — they scale faster than other gear. */
    static final double PER_LEVEL_AXE = 0.15;

    /** How much of an item's vanilla max durability each tier adds to the highest max it can roll. */
    static final double MAX_DURABILITY_PER_LEVEL = 0.02;

    /** The same for armour and shields: double. */
    static final double MAX_DURABILITY_PER_LEVEL_PROTECTIVE = 2.0 * MAX_DURABILITY_PER_LEVEL;

    private ItemStatLevelScaling() {}

    /** Per-tier bonus rate for an item, by whether it is an axe. Pure. */
    static double perLevelRate(boolean isAxe) {
        return isAxe ? PER_LEVEL_AXE : PER_LEVEL_DEFAULT;
    }

    /** Flat primary-stat bonus at {@code difficultyTier}; {@code 0.0} at tier ≤ 0. Pure. */
    static double bonusFor(boolean isAxe, int difficultyTier) {
        return difficultyTier <= 0 ? 0.0 : perLevelRate(isAxe) * difficultyTier;
    }

    /**
     * Highest max durability {@code stack} can roll at {@code difficultyTier}, as a multiple of
     * vanilla — pass to {@code StatsModifier.applyMaxDurability(stack, rng, factor)}, which rolls
     * uniformly between vanilla and it. Takes the same tier as {@link #primaryStatBonus}. Armour and
     * shields grow twice as fast as everything else.
     */
    public static double maxDurabilityFactor(ItemStack stack, int difficultyTier) {
        boolean protective = stack.getItem() instanceof ArmorItem || stack.getItem() instanceof ShieldItem;
        return maxDurabilityFactor(protective, difficultyTier);
    }

    /** As above, by whether the item is armour or a shield; {@code 1.0} at tier ≤ 0. Pure. */
    static double maxDurabilityFactor(boolean protective, int difficultyTier) {
        double rate = protective ? MAX_DURABILITY_PER_LEVEL_PROTECTIVE : MAX_DURABILITY_PER_LEVEL;
        return 1.0 + rate * Math.max(0, difficultyTier);
    }

    /**
     * The post-material-cap difficulty tier used to keep gear scaling once its material
     * pool has ceilinged: {@code max(0, difficultyTier - materialCapLevel)}. Zero at or
     * below the cap (no bonus while the material is still improving toward netherite),
     * then climbs one-for-one above it. Feed the result to {@link #bonusFor} /
     * {@link #primaryStatBonus} so regular hostile gear keeps getting stronger past the
     * netherite plateau (see {@link ProceduralTiers#MATERIAL_CAP_LEVEL}). Pure (params
     * in) so it is unit-testable without a Minecraft bootstrap.
     */
    static int pastCapTier(int difficultyTier, int materialCapLevel) {
        return Math.max(0, difficultyTier - materialCapLevel);
    }

    /**
     * The tier feeding the bonus on a bow a mob already holds. Melee hostiles wait for
     * {@link #pastCapTier} because their material improves up to the cap; a bow has no material
     * ladder, so it would otherwise stay flat for the first 50 tiers. Scales off the full tier
     * unless stat scaling is off. Pure.
     */
    static int heldBowTier(boolean statScalingOn, int difficultyTier) {
        return statScalingOn ? difficultyTier : 0;
    }

    /**
     * Flat amount to add to {@code stack}'s primary AIS stat at the given carriage
     * difficulty tier — pass straight to
     * {@code StatsModifier.applyStats(stack, rng, primaryStatBonus)}. Axes scale faster
     * ({@link #PER_LEVEL_AXE}); everything else uses {@link #PER_LEVEL_DEFAULT}.
     */
    public static double primaryStatBonus(ItemStack stack, int difficultyTier) {
        return bonusFor(stack.getItem() instanceof AxeItem, difficultyTier);
    }

    /**
     * The difficulty tier {@code stack}'s primary stat points to: {@link #primaryStatBonus} run backwards, from how
     * far the stat is above the plain item's. An estimate, as the random roll is in there too: a few dozen tiers
     * either way. 0 for anything no stronger than plain.
     */
    public static int levelFromStats(ItemStack stack) {
        if (stack.isEmpty()) return 0;
        double gained = ItemPowerScore.baseStat(stack) - ItemPowerScore.baseStat(new ItemStack(stack.getItem()));
        return levelFor(stack.getItem() instanceof AxeItem, gained);
    }

    /** The tier whose {@link #bonusFor} is {@code bonus}; 0 at no bonus or below. Pure. */
    static int levelFor(boolean isAxe, double bonus) {
        return (int) Math.max(0, Math.round(bonus / perLevelRate(isAxe)));
    }
}

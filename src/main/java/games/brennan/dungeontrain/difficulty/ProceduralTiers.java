package games.brennan.dungeontrain.difficulty;

import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Generates a {@link DifficultyTier} on the fly for any non-negative level,
 * replacing the prior 5-rung data-driven {@code tiers.json} ladder with a
 * smooth procedural curve.
 *
 * <p>Levels 1–58 ramp through six armor and six weapon material bands
 * (leather → copper → chainmail → iron → diamond → netherite for armor;
 * wood → stone → copper → iron → diamond → netherite for weapons and tools).
 * Bands overlap so transitions are gradual: at level 1 you see rare leather;
 * by level 5 leather is common and copper starts appearing rarely; by level 58
 * everything is netherite. Copper (VanillaBackport) was inserted as its own band,
 * not overlapped onto a neighbour: the bands before it kept their curves and every
 * band after it moved 8 levels later. Golden gear sprinkles in at a constant low
 * weight as a flavor "rare drop" across all levels.</p>
 *
 * <p>Above level 50 the gear pools stay pinned to netherite. Additional
 * potion effects layer in at progressively higher levels, and the effect
 * amplifier cap ticks up every 25 levels (28 past level 100) — keeping post-cap progression
 * meaningful well beyond level 100. Each mob rolls its amplifier between a slowly
 * climbing {@link Minimum} and that cap, so a deep mob can still be slow or weak
 * in any one buff. How often a mob gets each buff at all climbs too
 * ({@link #MISS_SHRINK_FROM_LEVEL}). See {@link EffectSoftCaps} for how Speed,
 * Resistance and Regeneration behave above level IV.</p>
 */
public final class ProceduralTiers {

    /** Sentinel for "never fades / never caps." */
    private static final int TOP = Integer.MAX_VALUE;

    /**
     * Difficulty level at which the armor/weapon <em>material</em> pool reaches its
     * ceiling — netherite full weight, i.e. {@code NETHERITE.fullStart}. Gear material
     * does not improve beyond this level (the pool stays a diamond+netherite mix
     * forever). Downstream scaling anchors here: {@link ItemStatLevelScaling#pastCapTier}
     * uses it so per-tier stat bonuses only take over once material has capped, letting
     * hostile gear keep getting stronger past the plateau. Keep in sync with
     * {@code NETHERITE.fullStart} below.
     */
    public static final int MATERIAL_CAP_LEVEL = 58;

    /**
     * Trapezoidal weight curve for one armor or weapon material.
     *
     * <p>The weight ramps from 5 at {@code rampStart} up to 100 at
     * {@code fullStart}, holds at 100 until {@code fullEnd}, and ramps
     * back to 0 by {@code rampEnd}. {@code rampEnd == TOP} = top tier;
     * weight stays at 100 forever once peak is reached.</p>
     */
    private record MaterialCurve(int rampStart, int fullStart, int fullEnd, int rampEnd) {
        int weight(int level) {
            if (level < rampStart) return 0;
            if (level < fullStart) {
                int span = fullStart - rampStart;
                if (span <= 0) return 100;
                return 5 + (95 * (level - rampStart)) / span;
            }
            if (level <= fullEnd) return 100;
            if (rampEnd == TOP) return 100;
            if (level < rampEnd) {
                int span = rampEnd - fullEnd;
                if (span <= 0) return 0;
                return Math.max(1, 100 - (100 * (level - fullEnd)) / span);
            }
            return 0;
        }
    }

    // Armor material progression. Each material peaks for ~10 levels and
    // overlaps with the next by ~5–8 levels. Copper sits between leather and
    // chainmail (vanilla's order by armour points) in what was chainmail's band;
    // chainmail and everything after it moved 8 levels later, so netherite caps at 58.
    private static final MaterialCurve LEATHER   = new MaterialCurve(1,   3,   8,  15);
    private static final MaterialCurve COPPER    = new MaterialCurve(5,  10,  18,  28);
    private static final MaterialCurve CHAINMAIL = new MaterialCurve(13, 18,  26,  36);
    private static final MaterialCurve IRON      = new MaterialCurve(21, 28,  38,  48);
    private static final MaterialCurve DIAMOND   = new MaterialCurve(33, 43,  53, TOP);
    private static final MaterialCurve NETHERITE = new MaterialCurve(46, 58, TOP, TOP);

    // Weapons and tools. Same shape, slightly earlier ramps (you arm before you
    // armor up in DT progression). Copper sits between stone and iron in what was
    // iron's band; iron and everything after it moved 8 levels later.
    private static final MaterialCurve WOOD_W       = new MaterialCurve(1,   3,   5,  10);
    private static final MaterialCurve STONE_W      = new MaterialCurve(5,  10,  15,  23);
    private static final MaterialCurve COPPER_W     = new MaterialCurve(13, 20,  28,  38);
    private static final MaterialCurve IRON_W       = new MaterialCurve(21, 28,  36,  46);
    private static final MaterialCurve DIAMOND_W    = new MaterialCurve(33, 43,  51, TOP);
    private static final MaterialCurve NETHERITE_W  = new MaterialCurve(46, 58, TOP, TOP);

    /**
     * Up to this level each effect's chance tops out at its own {@code maxChance}. Past it, the chance
     * of missing the effect halves every {@link #MISS_HALVES_EVERY_LEVELS} and never reaches 0. Jump
     * Boost is left out: it stays a roll of the dice at every level.
     */
    static final int MISS_SHRINK_FROM_LEVEL = 100;

    /** Levels it takes a mob's chance of missing an effect to halve. */
    static final int MISS_HALVES_EVERY_LEVELS = 150;

    /**
     * Past this level Resistance's cap climbs every {@link #RESISTANCE_SLOW_AMP_EVERY_LEVELS} instead:
     * almost every deep mob has some Resistance, so the old pace would leave them far too tough.
     */
    static final int RESISTANCE_SLOWS_AT_LEVEL = 250;

    static final int RESISTANCE_SLOW_AMP_EVERY_LEVELS = 100;

    /**
     * How a buff's minimum (the lowest amplifier a mob may roll) climbs. It becomes level II at
     * {@code startLevel}, a difficulty level after {@link MobEffectOffsets}, then gains one every
     * {@code everyLevels}. It climbs slower than the cap, so weak rolls stay possible. The
     * starts are staggered so that no two minimums ever go up at the same level.
     */
    enum Minimum {
        /** Always level I. */
        NONE(TOP, 1),
        ABSORPTION(225, 150),
        /**
         * The fastest climb, so deep mobs stop rolling trivial hits. The others all step on multiples of
         * 25 and this start keeps every step between them; a start divisible by 5 would clash.
         */
        STRENGTH(132, 85),
        RESISTANCE(400, 150),
        /** No earlier or faster than this: slow mobs must still turn up at every level. */
        SPEED(450, 150),
        /** Slower than the rest, or it would catch Haste's own cap ({@link #HASTE_AMP_EVERY_LEVELS}). */
        HASTE(500, 300);

        private final int startLevel;
        private final int everyLevels;

        Minimum(int startLevel, int everyLevels) {
            this.startLevel = startLevel;
            this.everyLevels = everyLevels;
        }

        /** The minimum at {@code level}, never above {@code cap}. */
        private int amplifier(int level, int cap) {
            int climbed = level < startLevel ? 0 : 1 + (level - startLevel) / everyLevels;
            return Math.min(cap, climbed);
        }
    }

    /** Levels between amplifier-cap increments for the levelled buffs, up to {@link #AMP_SLOWS_AT_LEVEL}. */
    private static final int AMP_EVERY_LEVELS = 25;

    /** Past this level the levelled buffs' caps climb every {@link #SLOW_AMP_EVERY_LEVELS} instead. */
    static final int AMP_SLOWS_AT_LEVEL = 100;

    static final int SLOW_AMP_EVERY_LEVELS = 28;

    /**
     * Haste only matters on mobs that dig, so it holds off until well after the first
     * digging-tool mob ({@link ToolTiers#TOOL_START_LEVEL}).
     */
    static final int HASTE_START_LEVEL = 120;

    /** Haste's amplifier climbs at 1/10 the early rate of the other buffs, and never slows further. */
    static final int HASTE_AMP_EVERY_LEVELS = AMP_EVERY_LEVELS * 10;

    static final ResourceLocation REGENERATION = ResourceLocation.withDefaultNamespace("regeneration");

    /** Regeneration stays uncommon at every level, before {@link #regenerationChance} lowers it further. */
    private static final double REGENERATION_MAX_CHANCE = 0.40;

    /** Regeneration's cap climbs at a quarter of the other buffs' early rate, and never slows further. */
    private static final int REGENERATION_AMP_EVERY_LEVELS = AMP_EVERY_LEVELS * 4;

    /** Levels Regeneration takes to reach {@link #REGENERATION_MAX_CHANCE}. */
    private static final int REGENERATION_RAMP_LEVELS = 100;

    /** Part of a mob's remaining chance of Regeneration that each level of Resistance leaves. */
    private static final double REGENERATION_KEPT_PER_RESISTANCE_LEVEL = 0.9;

    /** Golden gear stays at a constant low weight at every level — flavor sprinkle. */
    private static final int GOLDEN_WEIGHT = 2;

    /**
     * Potion effect curve. {@code startLevel} is where the effect first
     * appears at any chance > 0; {@code ampEveryLevels} = how many levels
     * between amplifier-cap increments (or {@link #TOP} to lock at amp 0).
     * {@code chanceRampLevels} = how many levels to climb from 0 to the
     * {@link #topChance}, which is {@code maxChance} until the miss chance
     * starts to shrink; {@code missShrinks} false keeps {@code maxChance} for good.
     * {@code minimum} = how its lowest amplifier climbs.
     * {@code slowAmpFrom} / {@code slowAmpEvery} = the level
     * past which the cap climbs at a slower pace ({@link #TOP} = never).
     */
    private record EffectCurve(String id, int startLevel, int ampEveryLevels, int chanceRampLevels, double maxChance,
                               Minimum minimum, boolean missShrinks, int slowAmpFrom, int slowAmpEvery) {
        EffectCurve(String id, int startLevel, int ampEveryLevels, int chanceRampLevels, double maxChance,
                    Minimum minimum) {
            this(id, startLevel, ampEveryLevels, chanceRampLevels, maxChance, minimum, true);
        }
        EffectCurve(String id, int startLevel, int ampEveryLevels, int chanceRampLevels, double maxChance,
                    Minimum minimum, boolean missShrinks) {
            this(id, startLevel, ampEveryLevels, chanceRampLevels, maxChance, minimum, missShrinks,
                ampEveryLevels == AMP_EVERY_LEVELS ? lastFastStep(startLevel) : TOP, SLOW_AMP_EVERY_LEVELS);
        }
        /** The effect's last cap increment by {@link #AMP_SLOWS_AT_LEVEL}, so the slower pace carries on from it. */
        private static int lastFastStep(int startLevel) {
            return AMP_SLOWS_AT_LEVEL - (AMP_SLOWS_AT_LEVEL - startLevel) % AMP_EVERY_LEVELS;
        }
        int minAmplifier(int level) {
            return minimum.amplifier(level, amplifier(level));
        }
        int amplifier(int level) {
            if (ampEveryLevels == TOP) return 0;
            int fastSteps = Math.max(0, (Math.min(level, slowAmpFrom) - startLevel) / ampEveryLevels);
            return level <= slowAmpFrom ? fastSteps : fastSteps + (level - slowAmpFrom) / slowAmpEvery;
        }
        double chance(int level) {
            if (level < startLevel) return 0.0;
            double progress = (double) (level - startLevel) / chanceRampLevels;
            return Math.min(1.0, progress) * topChance(level);
        }
        private double topChance(int level) {
            if (!missShrinks || level <= MISS_SHRINK_FROM_LEVEL) return maxChance;
            double halvings = (double) (level - MISS_SHRINK_FROM_LEVEL) / MISS_HALVES_EVERY_LEVELS;
            return 1.0 - (1.0 - maxChance) * Math.pow(0.5, halvings);
        }
    }

    /**
     * Effects in order of when they enter the pool. The first four mirror
     * the prior data-driven tiers; the remainder kick in above level 50
     * to keep difficulty climbing once gear is maxed at netherite. All
     * thresholds halved from the original 100-level scale.
     */
    private static final List<EffectCurve> EFFECTS = List.of(
        new EffectCurve("minecraft:speed",           15, AMP_EVERY_LEVELS, 15, 0.80, Minimum.SPEED),
        new EffectCurve("minecraft:strength",        25, AMP_EVERY_LEVELS, 20, 0.90, Minimum.STRENGTH),
        new EffectCurve("minecraft:resistance",      35, AMP_EVERY_LEVELS, 25, 0.80, Minimum.RESISTANCE, true,
            RESISTANCE_SLOWS_AT_LEVEL, RESISTANCE_SLOW_AMP_EVERY_LEVELS),
        new EffectCurve("minecraft:fire_resistance", 40, TOP, 20, 0.70, Minimum.NONE),
        new EffectCurve("minecraft:regeneration",    50, REGENERATION_AMP_EVERY_LEVELS, REGENERATION_RAMP_LEVELS,
            REGENERATION_MAX_CHANCE, Minimum.NONE, false),
        new EffectCurve("minecraft:jump_boost",      60, AMP_EVERY_LEVELS, 25, 0.60, Minimum.NONE, false),
        new EffectCurve("minecraft:absorption",      80, AMP_EVERY_LEVELS, 25, 0.70, Minimum.ABSORPTION),
        new EffectCurve("minecraft:slow_falling",    90, TOP, 25, 0.50, Minimum.NONE),
        new EffectCurve("minecraft:haste", HASTE_START_LEVEL, HASTE_AMP_EVERY_LEVELS, 25, 0.60, Minimum.HASTE)
    );

    private ProceduralTiers() {}

    /**
     * Build a tier for the given level. {@code level <= 0} returns
     * {@code null} (callers treat that as vanilla baseline — no gear, no
     * effects).
     */
    public static DifficultyTier tierFor(int level) {
        if (level <= 0) return null;
        return new DifficultyTier(
            "level_" + level,
            armorSet(level),
            weaponSet(level),
            effectsAt(level),
            enchantAt(level)
        );
    }

    /**
     * Dominant mob weapon material at {@code level}, as a stage rank:
     * 0 = none ({@code level <= 0}), 1 = wood, 2 = stone or copper, 3 = iron, 4 = diamond,
     * 5 = netherite. Copper shares stone's rank so its band does not add a step to the
     * villager trade ladder; it only delays iron's. "Dominant" = the highest-weight material in the weapon pool at
     * that level — the band shown in the difficulty chart. Ties resolve to the lower
     * material (diamond over netherite at their shared cap), which is irrelevant to
     * callers that clamp at diamond.
     *
     * <p>Used by {@code VillagerTrainSpawnEvents} to pair the villager trade-level
     * cap to the mob weapon stage, so the two progressions stay in lockstep even if
     * the material curves below are retuned.</p>
     */
    public static int dominantWeaponStage(int level) {
        if (level <= 0) return 0;
        int[] weights = {
            WOOD_W.weight(level),
            Math.max(STONE_W.weight(level), COPPER_W.weight(level)),
            IRON_W.weight(level),
            DIAMOND_W.weight(level),
            NETHERITE_W.weight(level),
        };
        int rank = 1;
        int best = weights[0];
        for (int i = 1; i < weights.length; i++) {
            if (weights[i] > best) {
                best = weights[i];
                rank = i + 1;
            }
        }
        return rank;
    }

    private static DifficultyTier.ArmorSet armorSet(int level) {
        double slotChance = Math.min(1.0, level / 12.5);
        return new DifficultyTier.ArmorSet(
            armorPool(level, "helmet"),
            armorPool(level, "chestplate"),
            armorPool(level, "leggings"),
            armorPool(level, "boots"),
            slotChance
        );
    }

    private static List<DifficultyTier.WeightedItem> armorPool(int level, String slotSuffix) {
        List<DifficultyTier.WeightedItem> out = new ArrayList<>();
        addIfPositive(out, "minecraft:leather_"   + slotSuffix, LEATHER.weight(level));
        addIfPositive(out, "minecraft:copper_"    + slotSuffix, COPPER.weight(level));
        addIfPositive(out, "minecraft:chainmail_" + slotSuffix, CHAINMAIL.weight(level));
        addIfPositive(out, "minecraft:iron_"      + slotSuffix, IRON.weight(level));
        addIfPositive(out, "minecraft:diamond_"   + slotSuffix, DIAMOND.weight(level));
        addIfPositive(out, "minecraft:netherite_" + slotSuffix, NETHERITE.weight(level));
        addIfPositive(out, "minecraft:golden_"    + slotSuffix, GOLDEN_WEIGHT);
        return out;
    }

    /**
     * A mob-gear spear's weight as a percentage of its sword's. Only mobs that can charge ever roll one
     * ({@link SpearUsers}), so for them spears sit between swords and axes. Package-private for
     * {@code ProceduralTiersSpearTest}.
     */
    static final int SPEAR_PERCENT_OF_SWORD = 75;

    static int spearWeight(int swordWeight) {
        return swordWeight * SPEAR_PERCENT_OF_SWORD / 100;
    }

    private static DifficultyTier.WeaponSet weaponSet(int level) {
        List<DifficultyTier.WeightedItem> pool = new ArrayList<>();
        // Swords carry the full material weight.
        addIfPositive(pool, "minecraft:wooden_sword",    WOOD_W.weight(level));
        addIfPositive(pool, "minecraft:stone_sword",     STONE_W.weight(level));
        addIfPositive(pool, "minecraft:copper_sword",    COPPER_W.weight(level));
        addIfPositive(pool, "minecraft:iron_sword",      IRON_W.weight(level));
        addIfPositive(pool, "minecraft:diamond_sword",   DIAMOND_W.weight(level));
        addIfPositive(pool, "minecraft:netherite_sword", NETHERITE_W.weight(level));
        addIfPositive(pool, "minecraft:golden_sword",    GOLDEN_WEIGHT);
        // Spears (VanillaBackport, a hard dependency) sit beside each sword at a fraction of its
        // weight, so mobs hold them less often than swords. Chest and vault loot keeps spears at
        // the sword's weight (scripts/loot/add-spears-and-copper.py); only mob gear is thinned.
        // Mobs that can't charge with a spear have them removed when they roll (SpearUsers).
        addIfPositive(pool, "minecraft:wooden_spear",    spearWeight(WOOD_W.weight(level)));
        addIfPositive(pool, "minecraft:stone_spear",     spearWeight(STONE_W.weight(level)));
        addIfPositive(pool, "minecraft:copper_spear",    spearWeight(COPPER_W.weight(level)));
        addIfPositive(pool, "minecraft:iron_spear",      spearWeight(IRON_W.weight(level)));
        addIfPositive(pool, "minecraft:diamond_spear",   spearWeight(DIAMOND_W.weight(level)));
        addIfPositive(pool, "minecraft:netherite_spear", spearWeight(NETHERITE_W.weight(level)));
        addIfPositive(pool, "minecraft:golden_spear",    spearWeight(GOLDEN_WEIGHT));
        // Axes carry half weight — present but less common than swords.
        addIfPositive(pool, "minecraft:wooden_axe",    WOOD_W.weight(level)      / 2);
        addIfPositive(pool, "minecraft:stone_axe",     STONE_W.weight(level)     / 2);
        addIfPositive(pool, "minecraft:copper_axe",    COPPER_W.weight(level)    / 2);
        addIfPositive(pool, "minecraft:iron_axe",      IRON_W.weight(level)      / 2);
        addIfPositive(pool, "minecraft:diamond_axe",   DIAMOND_W.weight(level)   / 2);
        addIfPositive(pool, "minecraft:netherite_axe", NETHERITE_W.weight(level) / 2);

        double chance = Math.min(1.0, level / 10.0);
        return new DifficultyTier.WeaponSet(pool, chance);
    }

    /** Pickaxe / shovel / axe share of a digging-tool pick ({@link ToolTiers}). */
    private static final int PICKAXE_SHARE = 50;
    private static final int SHOVEL_SHARE  = 30;
    private static final int AXE_SHARE     = 20;

    /**
     * Digging-tool pool at {@code level}: pickaxes, shovels and axes, each material weighted by the
     * same curves as the weapon pool so a mob's tool matches its sword. Whether a mob gets one at
     * all is {@link ToolTiers#toolChance}.
     */
    static List<DifficultyTier.WeightedItem> toolPool(int level) {
        List<DifficultyTier.WeightedItem> pool = new ArrayList<>();
        String[] materials = {"wooden", "stone", "copper", "iron", "diamond", "netherite"};
        int[] weights = {
            WOOD_W.weight(level),
            STONE_W.weight(level),
            COPPER_W.weight(level),
            IRON_W.weight(level),
            DIAMOND_W.weight(level),
            NETHERITE_W.weight(level),
        };
        for (int i = 0; i < materials.length; i++) {
            addToolTrio(pool, materials[i], weights[i]);
        }
        addToolTrio(pool, "golden", GOLDEN_WEIGHT);
        return pool;
    }

    private static void addToolTrio(List<DifficultyTier.WeightedItem> pool, String material, int weight) {
        addIfPositive(pool, "minecraft:" + material + "_pickaxe", weight * PICKAXE_SHARE);
        addIfPositive(pool, "minecraft:" + material + "_shovel",  weight * SHOVEL_SHARE);
        addIfPositive(pool, "minecraft:" + material + "_axe",     weight * AXE_SHARE);
    }

    /**
     * Potion effects a mob gets at {@code level}; empty at or below level 0. The applier calls
     * this with the level shifted by {@link MobEffectOffsets} so late-appearing mobs and babies
     * start their buffs later.
     */
    public static List<DifficultyTier.EffectSpec> effectsFor(int level) {
        return level <= 0 ? List.of() : effectsAt(level);
    }

    /**
     * Chance of Regeneration for a mob that already has {@code resistanceLevel} levels of Resistance
     * (0 = none): each level takes a tenth off, so few mobs are both hard to hurt and quick to heal.
     */
    static double regenerationChance(double chance, int resistanceLevel) {
        return chance * Math.pow(REGENERATION_KEPT_PER_RESISTANCE_LEVEL, Math.max(0, resistanceLevel));
    }

    private static List<DifficultyTier.EffectSpec> effectsAt(int level) {
        List<DifficultyTier.EffectSpec> out = new ArrayList<>();
        for (EffectCurve ec : EFFECTS) {
            double chance = ec.chance(level);
            if (chance <= 0) continue;
            out.add(new DifficultyTier.EffectSpec(
                ResourceLocation.parse(ec.id()),
                ec.minAmplifier(level),
                ec.amplifier(level),
                -1, // infinite duration
                chance
            ));
        }
        return out;
    }

    private static DifficultyTier.EnchantSpec enchantAt(int level) {
        // Vanilla enchanting-table levels cap at 30; we let it climb past
        // that for post-cap (level > 50) progression.
        int maxLevel = Math.min(50, level);
        double chance = Math.min(1.0, level / 37.5);
        return new DifficultyTier.EnchantSpec(maxLevel, chance, false);
    }

    private static void addIfPositive(List<DifficultyTier.WeightedItem> out, String itemId, int weight) {
        if (weight <= 0) return;
        out.add(new DifficultyTier.WeightedItem(ResourceLocation.parse(itemId), weight));
    }
}

package games.brennan.dungeontrain.difficulty;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Which mobs may be handed a spear by the difficulty gear roll.
 *
 * <p>A spear is slow because its user charges, passes the target and backs off before the next charge.
 * VanillaBackport, like vanilla, teaches that only to zombies (husks, drowned and zombified piglins
 * included) and piglins. Any other mob holding one stands still and stabs once a second at spear
 * reach, so it gets a sword or an axe instead.</p>
 *
 * <p>Baby zombies are fast and hard to hit, so they start later: none before
 * {@link #BABY_ZOMBIE_SPEAR_START_LEVEL}, then rarely, climbing ever more gently until
 * they match adults at level 250 ({@link #babyZombieSpearFraction}).</p>
 */
public final class SpearUsers {

    private static final String SPEAR_SUFFIX = "_spear";

    /** First difficulty level a baby zombie may hold a spear. */
    static final int BABY_ZOMBIE_SPEAR_START_LEVEL = 20;

    /** Part of armed baby zombies holding a spear at the start level. */
    private static final double BABY_ZOMBIE_SPEARS_AT_START = 0.02;

    /** Difficulty level where that part reaches {@link #BABY_ZOMBIE_SPEARS_AT_MID}. */
    static final int BABY_ZOMBIE_SPEAR_MID_LEVEL = 40;

    private static final double BABY_ZOMBIE_SPEARS_AT_MID = 0.13;

    /**
     * Levels over which the logarithmic climb bends: lower flattens it sooner. At 9.5 baby zombies match
     * adults (a third) at level 250.
     */
    private static final double BABY_ZOMBIE_SPEAR_BEND_LEVELS = 9.5;

    /** Combined sword and axe weight against the full spear weight in {@link ProceduralTiers}' weapon pool. */
    private static final double OTHERS_PER_SPEAR = 150.0 / ProceduralTiers.SPEAR_PERCENT_OF_SWORD;

    private SpearUsers() {}

    /** True for the mobs VanillaBackport gives the spear charge to. Piglin brutes are not among them. */
    public static boolean canCharge(Mob mob) {
        return mob instanceof Zombie || mob instanceof Piglin;
    }

    /**
     * {@code pool} as {@code mob} may roll it at difficulty {@code level}: spears removed for a mob that
     * can't charge, thinned by {@link #babyZombieSpearShare} for a baby zombie, unchanged for any other.
     */
    static List<DifficultyTier.WeightedItem> weaponsFor(Mob mob, List<DifficultyTier.WeightedItem> pool, int level) {
        if (!canCharge(mob)) return withoutSpears(pool);
        return isBabyZombie(mob) ? withSpearShare(pool, babyZombieSpearShare(level)) : pool;
    }

    /**
     * VanillaBackport's own default equipment sometimes puts a spear in a zombie's hand before DT's gear
     * roll. Call right after {@code finalizeSpawn}: a baby zombie keeps that spear only as often as
     * {@link #babyZombieSpearShare} allows; otherwise its hand is emptied for the gear roll to fill.
     */
    public static void thinDefaultSpear(Mob mob, int level, RandomSource rng) {
        if (!isBabyZombie(mob) || !isSpear(mob.getItemBySlot(EquipmentSlot.MAINHAND))) return;
        if (rng.nextDouble() < babyZombieSpearShare(level)) return;
        mob.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
    }

    /** The part (0 to 1) of armed baby zombies meant to hold a spear at {@code level}, before the adult rate caps it. */
    static double babyZombieSpearFraction(int level) {
        if (level < BABY_ZOMBIE_SPEAR_START_LEVEL) return 0.0;
        double climbed = climb(level) / climb(BABY_ZOMBIE_SPEAR_MID_LEVEL);
        return BABY_ZOMBIE_SPEARS_AT_START + (BABY_ZOMBIE_SPEARS_AT_MID - BABY_ZOMBIE_SPEARS_AT_START) * climbed;
    }

    private static double climb(int level) {
        return Math.log1p((level - BABY_ZOMBIE_SPEAR_START_LEVEL) / BABY_ZOMBIE_SPEAR_BEND_LEVELS);
    }

    /**
     * What to multiply a baby zombie's spear weights by at {@code level} (0 to 1, where 1 is the adult rate)
     * so that {@link #babyZombieSpearFraction} of the armed ones roll a spear.
     */
    static double babyZombieSpearShare(int level) {
        double fraction = babyZombieSpearFraction(level);
        if (fraction >= 1.0) return 1.0;
        return Math.min(1.0, OTHERS_PER_SPEAR * fraction / (1.0 - fraction));
    }

    /** {@code pool} with every spear's weight multiplied by {@code share}; a spear left with no weight is dropped. */
    static List<DifficultyTier.WeightedItem> withSpearShare(List<DifficultyTier.WeightedItem> pool, double share) {
        return pool.stream()
                .map(w -> isSpear(w.item()) ? new DifficultyTier.WeightedItem(w.item(), (int) Math.round(w.weight() * share)) : w)
                .filter(w -> w.weight() > 0)
                .toList();
    }

    static List<DifficultyTier.WeightedItem> withoutSpears(List<DifficultyTier.WeightedItem> pool) {
        return pool.stream().filter(w -> !isSpear(w.item())).toList();
    }

    private static boolean isBabyZombie(Mob mob) {
        return mob instanceof Zombie && mob.isBaby();
    }

    private static boolean isSpear(ItemStack stack) {
        return !stack.isEmpty() && isSpear(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    private static boolean isSpear(ResourceLocation item) {
        return item.getPath().endsWith(SPEAR_SUFFIX);
    }
}

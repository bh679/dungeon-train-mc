package games.brennan.dungeontrain.difficulty;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.monster.piglin.Piglin;

import java.util.List;

/**
 * Which mobs may be handed a spear by the difficulty gear roll.
 *
 * <p>A spear is slow because its user charges, passes the target and backs off before the next charge.
 * VanillaBackport, like vanilla, teaches that only to zombies (husks, drowned and zombified piglins
 * included) and piglins. Any other mob holding one stands still and stabs once a second at spear
 * reach, so it gets a sword or an axe instead.</p>
 */
public final class SpearUsers {

    private static final String SPEAR_SUFFIX = "_spear";

    private SpearUsers() {}

    /** True for the mobs VanillaBackport gives the spear charge to. Piglin brutes are not among them. */
    public static boolean canCharge(Mob mob) {
        return mob instanceof Zombie || mob instanceof Piglin;
    }

    /** {@code pool} as {@code mob} may roll it: unchanged for a mob that can charge, spears removed for any other. */
    static List<DifficultyTier.WeightedItem> weaponsFor(Mob mob, List<DifficultyTier.WeightedItem> pool) {
        return canCharge(mob) ? pool : withoutSpears(pool);
    }

    static List<DifficultyTier.WeightedItem> withoutSpears(List<DifficultyTier.WeightedItem> pool) {
        return pool.stream().filter(w -> !w.item().getPath().endsWith(SPEAR_SUFFIX)).toList();
    }
}

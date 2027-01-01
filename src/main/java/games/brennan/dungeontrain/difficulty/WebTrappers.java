package games.brennan.dungeontrain.difficulty;

import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Which deep-run mobs carry cobwebs to trap a player with ({@code combat.MobWebTrapGoal}), and how many. The
 * stack in the off-hand is the whole supply, so it is saved with the mob and players can see it shrink.
 */
public final class WebTrappers {

    /** First Diff-Level at which a mob may carry cobwebs. */
    public static final int START_LEVEL = 300;
    /** Most webs a mob may carry at {@link #START_LEVEL}. */
    static final int FIRST_MAX_WEBS = 2;
    /** Levels for one more web at most. */
    static final int LEVELS_PER_WEB = 50;
    /** Most webs any mob carries: a full stack. */
    static final int MAX_WEBS = 64;

    private WebTrappers() {}

    static double chance(int level) {
        return AbilityCurve.share(level, START_LEVEL);
    }

    /** Most webs a mob may carry at {@code level}; each gets a random number from 1 up to it. */
    static int maxWebs(int level) {
        return level < START_LEVEL ? 0 : Math.min(MAX_WEBS, FIRST_MAX_WEBS + (level - START_LEVEL) / LEVELS_PER_WEB);
    }

    /** Rolls cobwebs into {@code mob}'s off-hand if it is free. */
    static boolean roll(Mob mob, int level, RandomSource rng, float dropChance) {
        if (level < START_LEVEL || !mob.getOffhandItem().isEmpty() || rng.nextDouble() >= chance(level)) return false;
        mob.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.COBWEB, 1 + rng.nextInt(maxWebs(level))));
        mob.setDropChance(EquipmentSlot.OFFHAND, dropChance);
        return true;
    }

    /** Whether {@code mob} has a cobweb left to place. */
    public static boolean hasWeb(Mob mob) {
        return mob.getOffhandItem().is(Items.COBWEB);
    }

    /** One cobweb placed. */
    public static void useWeb(Mob mob) {
        ItemStack held = mob.getOffhandItem();
        mob.setItemSlot(EquipmentSlot.OFFHAND, held.getCount() <= 1 ? ItemStack.EMPTY : held.copyWithCount(held.getCount() - 1));
    }
}

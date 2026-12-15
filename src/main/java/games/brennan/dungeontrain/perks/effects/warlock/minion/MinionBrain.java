package games.brennan.dungeontrain.perks.effects.warlock.minion;

import games.brennan.playermob.entity.PlayerMobEntity;
import games.brennan.playermob.entity.goal.BlockArrowsGoal;
import games.brennan.playermob.entity.goal.DoorOperationGoal;
import games.brennan.playermob.entity.goal.EatFoodGoal;
import games.brennan.playermob.entity.goal.FireBucketGoal;
import games.brennan.playermob.entity.goal.PlayerMobDoorGoal;
import games.brennan.playermob.entity.goal.WeaponAwareAttackGoal;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.RangedAttackGoal;
import net.minecraft.world.entity.ai.goal.RangedBowAttackGoal;
import net.minecraft.world.entity.ai.goal.RangedCrossbowAttackGoal;
import net.minecraft.world.entity.ai.goal.SwellGoal;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.piglin.Piglin;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Turns a mob's own mind into a minion's: it keeps how it fights, swims and opens doors, loses everything
 * else (hunting players, raiding chests, gifts, shopping, wandering, digging), and follows its owner.
 * Run on every join, since goals are not saved.
 */
final class MinionBrain {

    private static final double FOLLOW_SPEED = 1.2;
    private static final int FOLLOW_PRIORITY = 5;

    /** The goals worth keeping. A list of what stays, so a goal a later version adds doesn't slip in. */
    private static final List<Class<? extends Goal>> KEPT = List.of(
        FloatGoal.class, MeleeAttackGoal.class, RangedAttackGoal.class, RangedBowAttackGoal.class,
        RangedCrossbowAttackGoal.class, SwellGoal.class, LookAtPlayerGoal.class, RandomLookAroundGoal.class,
        FireBucketGoal.class, PlayerMobDoorGoal.class, DoorOperationGoal.class, BlockArrowsGoal.class,
        WeaponAwareAttackGoal.class, EatFoodGoal.class);

    private MinionBrain() {}

    static boolean keeps(Class<?> goal) {
        return KEPT.stream().anyMatch(k -> k.isAssignableFrom(goal));
    }

    static void install(Mob mob) {
        mob.targetSelector.removeAllGoals(g -> true);
        mob.goalSelector.removeAllGoals(g -> !keeps(g.getClass()));
        if (mob instanceof Piglin piglin) installPiglin(piglin);
        mob.goalSelector.addGoal(FOLLOW_PRIORITY, new MinionFollowGoal(mob, mob instanceof PlayerMobEntity ? 1.0 : FOLLOW_SPEED));
        mob.setCanPickUpLoot(false);
        mob.setPersistenceRequired();
        AttributeInstance aid = mob.getAttribute(Attributes.SPAWN_REINFORCEMENTS_CHANCE);
        if (aid != null) {
            aid.removeModifiers();
            aid.setBaseValue(0.0); // a hurt zombie calls wild zombies in, which would turn on the owner
        }
    }

    /** Piglins think with a brain, not goals. Emptied, the goal list runs them like the rest. */
    private static void installPiglin(Piglin piglin) {
        piglin.getBrain().removeAllBehaviors();
        piglin.setImmuneToZombification(true);
        piglin.goalSelector.addGoal(0, new FloatGoal(piglin));
        piglin.goalSelector.addGoal(3, new RangedCrossbowAttackGoal<>(piglin, 1.0, 8.0f));
        piglin.goalSelector.addGoal(4, new MeleeAttackGoal(piglin, 1.0, false) {
            @Override
            public boolean canUse() {
                return !piglin.isHolding(s -> s.getItem() instanceof net.minecraft.world.item.CrossbowItem) && super.canUse();
            }
        });
        piglin.goalSelector.addGoal(8, new RandomLookAroundGoal(piglin));
    }

    /** Sends the minion at {@code target}, or calls it off with null. Piglins read theirs from memory. */
    static void fight(Mob mob, @Nullable LivingEntity target) {
        mob.setTarget(target);
        if (!(mob instanceof Piglin)) return;
        mob.getBrain().eraseMemory(MemoryModuleType.ANGRY_AT);
        if (target == null) mob.getBrain().eraseMemory(MemoryModuleType.ATTACK_TARGET);
        else mob.getBrain().setMemory(MemoryModuleType.ATTACK_TARGET, target);
        mob.setAggressive(target != null);
    }
}

package games.brennan.dungeontrain.combat;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;

import java.util.function.Function;

/**
 * Gives a mob the goals for what the difficulty roll handed it: blocks ({@link MobBuildGoal},
 * {@link MobBlockExitGoal}), cobwebs ({@link MobWebTrapGoal}) and ender pearls ({@link MobPearlGoal}). Each goal
 * refuses a mob without the supplies. Safe to call again, at the roll and on load.
 */
public final class MobTrickGoals {

    private MobTrickGoals() {}

    public static void attach(Mob mob) {
        MobBuildGoal.attach(mob);
        MobBlockExitGoal.attach(mob);
        MobWebTrapGoal.attach(mob);
        MobPearlGoal.attach(mob);
    }

    /** Add the goal {@code make} builds, unless {@code mob} already has one of {@code type}. */
    static void addOnce(Mob mob, int priority, Class<? extends Goal> type, Function<Mob, ? extends Goal> make) {
        for (WrappedGoal wrapped : mob.goalSelector.getAvailableGoals()) {
            if (type.isInstance(wrapped.getGoal())) return;
        }
        mob.goalSelector.addGoal(priority, make.apply(mob));
    }
}

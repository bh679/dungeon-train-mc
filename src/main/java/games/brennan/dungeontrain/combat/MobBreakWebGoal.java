package games.brennan.dungeontrain.combat;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.monster.Enemy;

/**
 * From Diff-Level {@link WebBreaking#OWN_LEVEL}, a hostile mob stuck in a cobweb with somebody to go after
 * breaks it ({@link WebBreaking}). On the train or in a dimensional room only, and respecting mob griefing.
 * Before that level its friends may free it ({@link MobFreeWebbedAllyGoal}).
 *
 * <p>Unlike in a boat ({@link MobBreakBoatGoal}) it claims neither its movement nor its aim: a web only slows a
 * mob, so it keeps crawling out, shooting and hitting while it works.</p>
 */
public final class MobBreakWebGoal extends Goal {

    static final int PRIORITY = 0;
    private static final int SEARCH_TICKS = 10;

    private final Mob mob;
    private final WebBreaking.Work work;
    private boolean stuck;
    private int nextSearchTick;

    private MobBreakWebGoal(Mob mob) {
        this.mob = mob;
        this.work = new WebBreaking.Work(mob);
    }

    /** Give a hostile {@code mob} the goal if it doesn't have it yet. */
    public static void attach(Mob mob) {
        if (mob.level().isClientSide() || !(mob instanceof Enemy)) return;
        for (WrappedGoal wrapped : mob.goalSelector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof MobBreakWebGoal) return;
        }
        mob.goalSelector.addGoal(PRIORITY, new MobBreakWebGoal(mob));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canUse() {
        // Cheapest test first: a mob with nobody to go after stops here.
        if (mob.tickCount < nextSearchTick || !BoatBreaking.isAfterSomeone(mob)) return false;
        nextSearchTick = mob.tickCount + SEARCH_TICKS;
        return mob.level() instanceof ServerLevel level
                && WebBreaking.freesItself(BoatBreaking.diffLevel(level))
                && WebBreaking.touching(level, mob) != null
                && BoatBreaking.allowedHere(level, mob);
    }

    @Override
    public boolean canContinueToUse() {
        return stuck && BoatBreaking.isAfterSomeone(mob);
    }

    @Override
    public void start() {
        stuck = true;
    }

    @Override
    public void tick() {
        stuck = mob.level() instanceof ServerLevel level && work.tick(level, mob);
    }

    @Override
    public void stop() {
        work.stop();
    }
}

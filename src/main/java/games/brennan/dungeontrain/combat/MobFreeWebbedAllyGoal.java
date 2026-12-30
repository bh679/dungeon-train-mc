package games.brennan.dungeontrain.combat;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;

/**
 * From Diff-Level {@link WebBreaking#ALLY_LEVEL}, a hostile mob breaks the cobwebs a nearby friend is stuck in
 * ({@link FreeAllyGoal}, {@link WebBreaking}).
 */
public final class MobFreeWebbedAllyGoal extends FreeAllyGoal {

    private final WebBreaking.Work work;

    private MobFreeWebbedAllyGoal(PathfinderMob mob) {
        super(mob);
        work = new WebBreaking.Work(mob);
    }

    /** Give a hostile {@code mob} that walks the goal if it doesn't have it yet. */
    public static void attach(Mob mob) {
        attach(mob, MobFreeWebbedAllyGoal.class, MobFreeWebbedAllyGoal::new);
    }

    @Override
    protected boolean freesAt(int diffLevel) {
        return WebBreaking.freesAllies(diffLevel);
    }

    /** The friend itself: it may be in several webs at once, and one helper clears them all. */
    @Override
    protected Object trapOf(ServerLevel level, Mob other) {
        return WebBreaking.touching(level, other) != null ? other : null;
    }

    @Override
    protected boolean work(ServerLevel level, int tick) {
        return work.tick(level, friend);
    }

    @Override
    protected void pauseWork() {
        work.stop();
    }
}

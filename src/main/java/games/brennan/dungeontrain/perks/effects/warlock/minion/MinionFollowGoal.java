package games.brennan.dungeontrain.perks.effects.warlock.minion;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/** Walks to the owner while there is nothing to fight. {@link MinionKeeper} teleports it when walking won't do. */
final class MinionFollowGoal extends Goal {

    private static final double START = 5.0, STOP = 3.0;
    private static final int REPATH_TICKS = 10;

    private final Mob mob;
    private final double speed;
    private ServerPlayer owner;
    private int repathIn;

    MinionFollowGoal(Mob mob, double speed) {
        this.mob = mob;
        this.speed = speed;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        owner = Minions.onlineOwner(mob);
        return follows(START);
    }

    @Override
    public boolean canContinueToUse() {
        return follows(STOP);
    }

    private boolean follows(double beyond) {
        return owner != null && owner.isAlive() && !owner.isSpectator() && owner.level() == mob.level()
            && mob.getTarget() == null && mob.distanceToSqr(owner) > beyond * beyond;
    }

    @Override
    public void start() {
        repathIn = 0;
    }

    @Override
    public void stop() {
        mob.getNavigation().stop();
    }

    @Override
    public void tick() {
        mob.getLookControl().setLookAt(owner, 10.0f, mob.getMaxHeadXRot());
        if (--repathIn > 0) return;
        repathIn = adjustedTickDelay(REPATH_TICKS);
        mob.getNavigation().moveTo(owner, speed);
    }
}

package games.brennan.dungeontrain.perks.effects.warlock;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.entity.ai.memory.WalkTarget;

import java.util.EnumSet;

/**
 * A converted mob with nothing to fight walks after its player, as a tamed wolf does: vanilla's
 * {@code FollowOwnerGoal} rules for a mob that isn't a {@code TamableAnimal}. It only walks;
 * {@link ConvertMobEvents} does the teleporting, which must work where the mob's goals don't tick.
 */
final class ConvertFollowGoal extends Goal {

    /** Ahead of strolling, fleeing the sun and attacking (which needs a target, when this one is off). */
    static final int PRIORITY = 1;
    private static final double SPEED = 1.0;
    private static final int REPATH_TICKS = 10;

    private final Mob mob;
    private int repathIn;

    ConvertFollowGoal(Mob mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        ServerPlayer player = ConvertMobEvents.followed(mob);
        return player != null && ConvertFollowMath.startsWalking(mob.distanceToSqr(player), mob.getTarget() != null);
    }

    @Override
    public boolean canContinueToUse() {
        ServerPlayer player = ConvertMobEvents.followed(mob);
        return player != null && ConvertFollowMath.keepsWalking(mob.distanceToSqr(player), mob.getTarget() != null);
    }

    @Override
    public void start() {
        repathIn = 0;
    }

    @Override
    public void stop() {
        mob.getNavigation().stop();
        if (steersByMemory()) mob.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
    }

    @Override
    public void tick() {
        ServerPlayer player = ConvertMobEvents.followed(mob);
        if (player == null) return;
        mob.getLookControl().setLookAt(player, 10.0F, mob.getMaxHeadXRot());
        if (--repathIn > 0) return;
        repathIn = adjustedTickDelay(REPATH_TICKS);
        if (steersByMemory()) {
            // piglins and hoglins walk where their brain says; a bare path would be overruled
            mob.getBrain().setMemory(MemoryModuleType.WALK_TARGET,
                new WalkTarget(player, (float) SPEED, (int) ConvertFollowMath.STOP));
        } else {
            mob.getNavigation().moveTo(player, SPEED);
        }
    }

    private boolean steersByMemory() {
        return mob.getBrain().checkMemory(MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED);
    }
}

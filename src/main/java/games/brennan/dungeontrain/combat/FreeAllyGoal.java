package games.brennan.dungeontrain.combat;

import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.pathfinder.Path;

import java.util.Comparator;
import java.util.EnumSet;
import java.util.function.Function;

/**
 * A hostile mob on foot that is after somebody walks to a nearby hostile mob stuck in something and breaks it
 * free. What holds the friend, and from which level it is freed, is the subclass's: a boat
 * ({@link MobFreeAllyGoal}) or a cobweb ({@link MobFreeWebbedAllyGoal}). On the train or in a dimensional room
 * only, and respecting mob griefing.
 *
 * <p>Fighting comes first: it leaves the friend alone while its target is within {@link #FIGHT_RANGE} or nearer
 * than the friend, or when it can't reach the friend. One mob works on a trap at a time; the rest keep
 * attacking.</p>
 */
abstract class FreeAllyGoal extends Goal {

    /** Above every attack goal, below breaking its own boat. */
    static final int PRIORITY = 1;
    /** How far off it notices a stuck friend. */
    static final double RANGE = 8.0;
    /** A target this close is fought instead. */
    static final double FIGHT_RANGE = 3.0;
    /** How often it looks for a friend to free. */
    private static final int SEARCH_TICKS = 10;
    /** Leaves friends alone this long after failing to get to one. */
    private static final int GIVE_UP_COOLDOWN_TICKS = 40;
    /** Longest walk to a friend before it gives up. */
    private static final int MAX_WALK_TICKS = 100;
    private static final int REPATH_TICKS = 10;
    /**
     * From the friend's middle to the helper's side. Outside a boat's own pull (about 1.7 at its corner),
     * which would otherwise seat the helper beside its friend.
     */
    private static final double REACH = 2.2;
    private static final double REACH_UP_DOWN = 2.0;

    protected final PathfinderMob mob;
    protected Mob friend;
    /** What holds the friend: helpers with the same one count as working on the same trap. */
    private Object trap;
    private int walkTicks;
    private int workTicks;
    private int nextSearchTick;

    protected FreeAllyGoal(PathfinderMob mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    /** Give a hostile {@code mob} that walks the goal {@code make} builds, if it has none of {@code type} yet. */
    protected static void attach(Mob mob, Class<? extends FreeAllyGoal> type, Function<PathfinderMob, FreeAllyGoal> make) {
        if (mob.level().isClientSide() || !(mob instanceof Enemy) || !(mob instanceof PathfinderMob walker)) return;
        for (WrappedGoal wrapped : mob.goalSelector.getAvailableGoals()) {
            if (type.isInstance(wrapped.getGoal())) return;
        }
        mob.goalSelector.addGoal(PRIORITY, make.apply(walker));
    }

    /** Whether mobs free each other from this at {@code diffLevel}. */
    protected abstract boolean freesAt(int diffLevel);

    /** What holds {@code other}, or null when nothing does or it is to be left alone. */
    protected abstract Object trapOf(ServerLevel level, Mob other);

    /**
     * One tick of breaking the friend free, in reach of it; {@code tick} counts from 1 each time it comes into
     * reach. False when it can't be done, and the helper gives up for a while.
     */
    protected abstract boolean work(ServerLevel level, int tick);

    /** The goal ended. Not called while stepping after a friend that moved: what is half broken stays so. */
    protected void endWork() {}

    /** Whether the friend comes before the fight: the target is neither close nor nearer than the friend. */
    static boolean friendFirst(double targetDistance, double friendDistance) {
        return targetDistance >= FIGHT_RANGE && targetDistance >= friendDistance;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canUse() {
        // Off the ground no path is ever found, which would look like a friend it can't reach.
        if (mob.isPassenger() || !mob.onGround() || mob.tickCount < nextSearchTick || !BoatBreaking.isAfterSomeone(mob)) return false;
        nextSearchTick = mob.tickCount + SEARCH_TICKS;
        if (!(mob.level() instanceof ServerLevel level)
                || mob.distanceTo(mob.getTarget()) < FIGHT_RANGE
                || !freesAt(BoatBreaking.diffLevel(level))
                || !BoatBreaking.allowedHere(level, mob)) {
            return false;
        }
        Mob found = level.getEntitiesOfClass(Mob.class, mob.getBoundingBox().inflate(RANGE), other -> canFree(level, other)).stream()
                .min(Comparator.comparingDouble(mob::distanceToSqr)).orElse(null);
        if (found == null) return false;
        if (!inReach(found)) {
            Path path = mob.getNavigation().createPath(found, 1);
            // No path at all is often a mob that has only just landed: look again soon.
            if (path == null) return false;
            if (!path.canReach()) {
                nextSearchTick = mob.tickCount + GIVE_UP_COOLDOWN_TICKS;
                return false;
            }
        }
        friend = found;
        trap = trapOf(level, found);
        return true;
    }

    private boolean canFree(ServerLevel level, Mob other) {
        LivingEntity target = mob.getTarget();
        if (other == mob || other == target || other.getTarget() == mob || !other.isAlive()) return false;
        if (!(other instanceof Enemy)) return false;
        // A stuck PlayerMob may be a player's friend.
        if (other instanceof PlayerMobEntity && !BoatBreaking.isAfterSomeone(other)) return false;
        double distance = mob.distanceTo(other);
        if (distance > RANGE || !friendFirst(mob.distanceTo(target), distance)) return false;
        Object holding = trapOf(level, other);
        return holding != null && !hasOtherHelper(other, holding);
    }

    /** Read off the other mobs' own goals, so a helper that dies or unloads never keeps a trap to itself. */
    private boolean hasOtherHelper(Mob stuck, Object holding) {
        return !mob.level().getEntitiesOfClass(PathfinderMob.class, stuck.getBoundingBox().inflate(RANGE * 2),
                other -> other != mob && other.isAlive() && isFreeing(other, holding)).isEmpty();
    }

    private static boolean isFreeing(Mob helper, Object holding) {
        for (WrappedGoal wrapped : helper.goalSelector.getAvailableGoals()) {
            if (wrapped.isRunning() && wrapped.getGoal() instanceof FreeAllyGoal goal && goal.trap == holding) return true;
        }
        return false;
    }

    @Override
    public boolean canContinueToUse() {
        return mob.level() instanceof ServerLevel level && !mob.isPassenger() && walkTicks <= MAX_WALK_TICKS
                && friend.isAlive()
                && BoatBreaking.isAfterSomeone(mob)
                && friendFirst(mob.distanceTo(mob.getTarget()), mob.distanceTo(friend))
                && trapOf(level, friend) == trap;
    }

    @Override
    public void start() {
        walkTicks = 0;
        workTicks = 0;
        // Drop the walk to its target. canUse's search aims the navigation at the friend but leaves the old path
        // in place, and moveTo would then take that path for the way to the friend.
        mob.getNavigation().stop();
        stopStrafing();
    }

    @Override
    public void stop() {
        if (walkTicks > MAX_WALK_TICKS) nextSearchTick = mob.tickCount + GIVE_UP_COOLDOWN_TICKS;
        mob.getNavigation().stop();
        endWork();
        friend = null;
        trap = null;
    }

    @Override
    public void tick() {
        if (!(mob.level() instanceof ServerLevel level)) return;
        BoatBreaking.lookAt(mob, friend.position());
        if (!inReach(friend)) {
            workTicks = 0;
            walkToFriend();
            return;
        }
        stand();
        if (!work(level, ++workTicks)) walkTicks = MAX_WALK_TICKS + 1;
    }

    private boolean inReach(Mob stuck) {
        double reach = REACH + mob.getBbWidth() / 2.0;
        double dx = stuck.getX() - mob.getX();
        double dz = stuck.getZ() - mob.getZ();
        return dx * dx + dz * dz <= reach * reach && Math.abs(stuck.getY() - mob.getY()) <= REACH_UP_DOWN
                && mob.getSensing().hasLineOfSight(stuck);
    }

    private void walkToFriend() {
        if (walkTicks++ % REPATH_TICKS == 0) mob.getNavigation().moveTo(friend, 1.0);
        // Piglins and other brain mobs walk to this memory, which their fighting keeps pointing at the target.
        if (mob.getBrain().checkMemory(MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED)) {
            mob.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(friend, 1.0F, 1));
        }
    }

    /** An archer's side-step outlives its bow goal and would carry it into the boat. */
    private void stopStrafing() {
        mob.setXxa(0.0F);
        mob.setZza(0.0F);
    }

    private void stand() {
        // A climbing mob's navigation keeps heading for the last place it was asked for, even once stopped.
        if (workTicks == 0) mob.getNavigation().createPath(mob.blockPosition(), 0);
        mob.getNavigation().stop();
        stopStrafing();
        mob.getMoveControl().setWantedPosition(mob.getX(), mob.getY(), mob.getZ(), 0.0);
        mob.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
    }
}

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
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.pathfinder.Path;

import java.util.Comparator;
import java.util.EnumSet;

/**
 * From Diff-Level {@link BoatBreaking#ALLY_LEVEL}, a hostile mob on foot that is after somebody walks to a
 * nearby hostile mob stuck in a boat and breaks the boat for it ({@link BoatBreaking}). On the train or in a
 * dimensional room only, and respecting mob griefing.
 *
 * <p>Fighting comes first: it leaves the boat alone while its target is within {@link #FIGHT_RANGE} or nearer
 * than the boat, or when it can't reach the boat. One mob works on a boat at a time; the rest keep attacking.
 * A boat with a player in it is never hit.</p>
 */
public final class MobFreeAllyGoal extends Goal {

    /** Above every attack goal, below breaking its own boat. */
    static final int PRIORITY = 1;
    /** How far off it notices a friend in a boat. */
    static final double RANGE = 8.0;
    /** A target this close is fought instead. */
    static final double FIGHT_RANGE = 3.0;
    /** How often it looks for a friend to free. */
    private static final int SEARCH_TICKS = 10;
    /** Leaves a boat alone this long after failing to get to it. */
    private static final int GIVE_UP_COOLDOWN_TICKS = 40;
    /** Longest walk to a boat before it gives up. */
    private static final int MAX_WALK_TICKS = 100;
    private static final int REPATH_TICKS = 10;
    /**
     * From the friend's middle to the helper's side. Outside a boat's own pull (about 1.7 at its corner),
     * which would otherwise seat the helper beside its friend.
     */
    private static final double REACH = 2.2;
    private static final double REACH_UP_DOWN = 2.0;

    private final PathfinderMob mob;
    private Mob friend;
    private Boat boat;
    private int walkTicks;
    private int hitTicks;
    private int nextSearchTick;

    private MobFreeAllyGoal(PathfinderMob mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    /** Give a hostile {@code mob} that walks the goal if it doesn't have it yet. */
    public static void attach(Mob mob) {
        if (mob.level().isClientSide() || !(mob instanceof Enemy) || !(mob instanceof PathfinderMob walker)) return;
        for (WrappedGoal wrapped : mob.goalSelector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof MobFreeAllyGoal) return;
        }
        mob.goalSelector.addGoal(PRIORITY, new MobFreeAllyGoal(walker));
    }

    /** Whether the friend comes before the fight: the target is neither close nor nearer than the boat. */
    static boolean friendFirst(double targetDistance, double friendDistance) {
        return targetDistance >= FIGHT_RANGE && targetDistance >= friendDistance;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canUse() {
        // Off the ground no path is ever found, which would look like a boat it can't reach.
        if (mob.isPassenger() || !mob.onGround() || mob.tickCount < nextSearchTick || !BoatBreaking.isAfterSomeone(mob)) return false;
        nextSearchTick = mob.tickCount + SEARCH_TICKS;
        if (!(mob.level() instanceof ServerLevel level)
                || mob.distanceTo(mob.getTarget()) < FIGHT_RANGE
                || !BoatBreaking.freesAllies(BoatBreaking.diffLevel(level))
                || !BoatBreaking.allowedHere(level, mob)) {
            return false;
        }
        Mob found = level.getEntitiesOfClass(Mob.class, mob.getBoundingBox().inflate(RANGE), this::canFree).stream()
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
        boat = (Boat) found.getRootVehicle();
        return true;
    }

    private boolean canFree(Mob other) {
        LivingEntity target = mob.getTarget();
        if (other == mob || other == target || other.getTarget() == mob || !other.isAlive()) return false;
        if (!(other instanceof Enemy) || !(other.getRootVehicle() instanceof Boat itsBoat)) return false;
        // A PlayerMob in a boat may be a player's friend out for a ride.
        if (other instanceof PlayerMobEntity && !BoatBreaking.isAfterSomeone(other)) return false;
        double distance = mob.distanceTo(other);
        return distance <= RANGE && friendFirst(mob.distanceTo(target), distance)
                && !carriesPlayer(itsBoat) && !hasOtherHelper(other, itsBoat);
    }

    private static boolean carriesPlayer(Boat boat) {
        for (var passenger : boat.getIndirectPassengers()) {
            if (passenger instanceof Player) return true;
        }
        return false;
    }

    /** Read off the other mobs' own goals, so a helper that dies or unloads never keeps a boat to itself. */
    private boolean hasOtherHelper(Mob seated, Boat itsBoat) {
        return !mob.level().getEntitiesOfClass(PathfinderMob.class, seated.getBoundingBox().inflate(RANGE * 2),
                other -> other != mob && other.isAlive() && isFreeing(other, itsBoat)).isEmpty();
    }

    private static boolean isFreeing(Mob helper, Boat itsBoat) {
        for (WrappedGoal wrapped : helper.goalSelector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof MobFreeAllyGoal goal) return wrapped.isRunning() && goal.boat == itsBoat;
        }
        return false;
    }

    @Override
    public boolean canContinueToUse() {
        return !mob.isPassenger() && walkTicks <= MAX_WALK_TICKS
                && !boat.isRemoved() && friend.isAlive() && friend.getRootVehicle() == boat
                && BoatBreaking.isAfterSomeone(mob)
                && friendFirst(mob.distanceTo(mob.getTarget()), mob.distanceTo(friend))
                && !carriesPlayer(boat);
    }

    @Override
    public void start() {
        walkTicks = 0;
        hitTicks = 0;
        // Drop the walk to its target. canUse's search aims the navigation at the friend but leaves the old path
        // in place, and moveTo would then take that path for the way to the friend.
        mob.getNavigation().stop();
        stopStrafing();
    }

    @Override
    public void stop() {
        if (walkTicks > MAX_WALK_TICKS) nextSearchTick = mob.tickCount + GIVE_UP_COOLDOWN_TICKS;
        mob.getNavigation().stop();
        friend = null;
        boat = null;
    }

    @Override
    public void tick() {
        if (!(mob.level() instanceof ServerLevel level)) return;
        BoatBreaking.lookAt(mob, friend.position());
        if (!inReach(friend)) {
            hitTicks = 0;
            walkToFriend();
            return;
        }
        stand();
        if (BoatBreaking.hitsOn(++hitTicks)) BoatBreaking.hit(level, mob, boat, friend.blockPosition());
    }

    private boolean inReach(Mob seated) {
        double reach = REACH + mob.getBbWidth() / 2.0;
        double dx = seated.getX() - mob.getX();
        double dz = seated.getZ() - mob.getZ();
        return dx * dx + dz * dz <= reach * reach && Math.abs(seated.getY() - mob.getY()) <= REACH_UP_DOWN
                && mob.getSensing().hasLineOfSight(seated);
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
        if (hitTicks == 0) mob.getNavigation().createPath(mob.blockPosition(), 0);
        mob.getNavigation().stop();
        stopStrafing();
        mob.getMoveControl().setWantedPosition(mob.getX(), mob.getY(), mob.getZ(), 0.0);
        mob.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
    }
}

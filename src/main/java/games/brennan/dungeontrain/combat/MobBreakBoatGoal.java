package games.brennan.dungeontrain.combat;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * From Diff-Level {@link BoatBreaking#OWN_LEVEL}, a hostile mob stuck in a boat with somebody to go after
 * looks down at it and hits it until it breaks ({@link BoatBreaking}). Only on the train or in a dimensional
 * room: anywhere else a boat holds a mob as it always has. Before that level its friends may free it
 * ({@link MobFreeAllyGoal}).
 *
 * <p>Respects mob griefing. A mob with no target sits still, so one seated as decoration stays put until it
 * notices somebody.</p>
 */
public final class MobBreakBoatGoal extends Goal {

    /** Above every attack goal: a skeleton stops shooting to free itself. */
    static final int PRIORITY = 0;
    /** How far ahead of its feet the mob looks: the boat's floor just in front of it. */
    private static final double LOOK_AHEAD = 0.6;

    private final Mob mob;
    private int ticks;

    private MobBreakBoatGoal(Mob mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    /** Give a hostile {@code mob} the goal if it doesn't have it yet. */
    public static void attach(Mob mob) {
        if (mob.level().isClientSide() || !(mob instanceof Enemy)) return;
        for (WrappedGoal wrapped : mob.goalSelector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof MobBreakBoatGoal) return;
        }
        mob.goalSelector.addGoal(PRIORITY, new MobBreakBoatGoal(mob));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canUse() {
        // The root, so a jockey's rider breaks out too. Cheapest test first: nearly every mob stops here.
        if (!mob.isPassenger() || !(mob.getRootVehicle() instanceof Boat)) return false;
        if (!(mob.level() instanceof ServerLevel level) || !BoatBreaking.isAfterSomeone(mob)) return false;
        return BoatBreaking.freesItself(BoatBreaking.diffLevel(level)) && BoatBreaking.allowedHere(level, mob);
    }

    @Override
    public void start() {
        ticks = 0;
        mob.getNavigation().stop();
    }

    @Override
    public void tick() {
        if (!(mob.level() instanceof ServerLevel level) || !(mob.getRootVehicle() instanceof Boat boat)) return;
        // A boat turns its rider's head back to the rider's own facing every tick, so turn that too.
        mob.setYRot(boat.getYRot());
        // Aimed from the mob's own feet: a boat on a carriage can report a far-off place.
        BoatBreaking.lookAt(mob, mob.position()
                .add(Vec3.directionFromRotation(0.0F, boat.getYRot()).scale(LOOK_AHEAD)));
        if (BoatBreaking.hitsOn(++ticks)) BoatBreaking.hit(level, mob, boat, mob.blockPosition());
    }
}

package games.brennan.dungeontrain.combat;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.Boat;

/**
 * From Diff-Level {@link BoatBreaking#ALLY_LEVEL}, a hostile mob breaks the boat a nearby friend is stuck in
 * ({@link FreeAllyGoal}, {@link BoatBreaking}). A boat with a player in it is never hit.
 */
public final class MobFreeAllyGoal extends FreeAllyGoal {

    private MobFreeAllyGoal(PathfinderMob mob) {
        super(mob);
    }

    /** Give a hostile {@code mob} that walks the goal if it doesn't have it yet. */
    public static void attach(Mob mob) {
        attach(mob, MobFreeAllyGoal.class, MobFreeAllyGoal::new);
    }

    @Override
    protected boolean freesAt(int diffLevel) {
        return BoatBreaking.freesAllies(diffLevel);
    }

    @Override
    protected Object trapOf(ServerLevel level, Mob other) {
        return other.getRootVehicle() instanceof Boat boat && !boat.isRemoved() && !carriesPlayer(boat) ? boat : null;
    }

    private static boolean carriesPlayer(Boat boat) {
        for (var passenger : boat.getIndirectPassengers()) {
            if (passenger instanceof Player) return true;
        }
        return false;
    }

    @Override
    protected boolean work(ServerLevel level, int tick) {
        if (BoatBreaking.hitsOn(tick) && friend.getRootVehicle() instanceof Boat boat) {
            BoatBreaking.hit(level, mob, boat, friend.blockPosition());
        }
        return true;
    }
}

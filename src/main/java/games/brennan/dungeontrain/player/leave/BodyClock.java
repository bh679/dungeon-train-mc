package games.brennan.dungeontrain.player.leave;

import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * When a left body's four minutes pass: only while the mobs of its carriage are awake. A carriage
 * stores its mobs once every player is far enough away ({@code train/ContentsDespawnController}), so
 * time that passed then would be time nothing could reach the body.
 *
 * <p>The players counted are the ones the carriage counts when it keeps its mobs awake: everyone in
 * the level, dead and spectating players included. And a party of dead players watching the body,
 * with nobody alive online, is waiting on it: its time then passes whatever else is true, so that
 * wait always ends.</p>
 */
public final class BodyClock {

    private BodyClock() {}

    /**
     * @param carriageLoaded   the body's carriage is in the world
     * @param mobsStored       that carriage's mobs are put away
     * @param nearestPlayerSq  squared distance from the carriage to the nearest player, or
     *                         {@link Double#MAX_VALUE} with none
     * @param awakeRadiusSq    squared distance inside which a carriage keeps its mobs
     * @param onlyTheDeadWait  nobody alive is online and a dead player is watching
     */
    public static boolean runs(boolean carriageLoaded, boolean mobsStored, double nearestPlayerSq,
                               double awakeRadiusSq, boolean onlyTheDeadWait) {
        return onlyTheDeadWait || (carriageLoaded && !mobsStored && nearestPlayerSq <= awakeRadiusSq);
    }

    /** Squared distance from the carriage centre to the nearest of {@code players}, or {@link Double#MAX_VALUE} with none. */
    public static double nearestSq(List<Vec3> players, double x, double y, double z) {
        double nearest = Double.MAX_VALUE;
        for (Vec3 player : players) {
            nearest = Math.min(nearest, player.distanceToSqr(x, y, z));
        }
        return nearest;
    }
}

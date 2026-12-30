package games.brennan.dungeontrain.player.leave;

/**
 * When a left body's four minutes pass: only while the mobs of its carriage are awake. A carriage
 * stores its mobs once every player is far enough away ({@code train/ContentsDespawnController}), so
 * time that passed then would be time nothing could reach the body.
 */
public final class BodyClock {

    private BodyClock() {}

    /**
     * @param carriageLoaded   the body's carriage is in the world
     * @param mobsStored       that carriage's mobs are put away
     * @param nearestPlayerSq  squared distance from the carriage to the nearest living player, or
     *                         {@link Double#MAX_VALUE} with none
     * @param awakeRadiusSq    squared distance inside which a carriage keeps its mobs
     */
    public static boolean runs(boolean carriageLoaded, boolean mobsStored, double nearestPlayerSq, double awakeRadiusSq) {
        return carriageLoaded && !mobsStored && nearestPlayerSq <= awakeRadiusSq;
    }
}

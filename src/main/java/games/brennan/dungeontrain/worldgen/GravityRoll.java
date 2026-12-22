package games.brennan.dungeontrain.worldgen;

import games.brennan.dungeontrain.config.DungeonTrainCommonConfig;

/**
 * Gravity roll: from the second lap on, gravity turns slowly around the track (a barrel roll) while the
 * train passes through the upside-down band. Down, then left, then up, then right, then down again.
 *
 * <p>The turn starts where the world flips (the band's first block) and always ends on whole turns at the
 * middle of the Reassembly. Lap 2 (doubling run 1) turns once, and every lap after turns four times as often
 * as the one before (twice as long, twice as fast): 1, 4, 16 turns. Lap 1 is untouched.</p>
 *
 * <p>Pure apart from the cycle read, so both sides work out the same angle from the synced cycle config
 * and a world X; no packet is needed. The player is pulled by {@code client.GravityRollClient}, the flight
 * check is kept quiet by {@link GravityRollServer}, and the wind stays off across the span
 * ({@code wind.WindZones}).</p>
 */
public final class GravityRoll {

    /** Highest run that still gets more turns; later runs keep its count so the double stays exact. */
    static final int MAX_TURN_RUN = 20;
    /** World blocks past the end of the turn over which the wind comes back. */
    public static final double WIND_RETURN_BLOCKS = 150.0;

    private GravityRoll() {}

    /** Whole turns on doubling run {@code run}: 0 on the first lap, then 1, 4, 16, … */
    public static double turns(int run) {
        if (run <= 0) return 0.0;
        int r = Math.min(run, MAX_TURN_RUN);
        return Math.pow(4.0, r - 1);
    }

    /** Roll angle in radians for progress {@code fraction} (0..1) on run {@code run}; 0 outside {@code [0, 1]}. */
    public static double angle(int run, double fraction) {
        if (fraction < 0.0 || fraction > 1.0) return 0.0;
        return 2.0 * Math.PI * turns(run) * fraction;
    }

    /**
     * Unit gravity direction at roll angle {@code theta}: {@code (0, −cos θ, −sin θ)}. Facing along the
     * track (+X), −Z is to the left, so gravity swings left first.
     */
    public static double[] direction(double theta) {
        return new double[] {0.0, -Math.cos(theta), -Math.sin(theta)};
    }

    /**
     * Velocity after a jump against gravity {@code dir}: the part of {@code v} along "up" (minus {@code dir})
     * is replaced by {@code jumpPower}, the rest kept — vanilla's jump (vertical speed set to the jump power)
     * turned to wherever up now is.
     */
    public static double[] jumpVelocity(double vx, double vy, double vz, double[] dir, double jumpPower) {
        double ux = -dir[0], uy = -dir[1], uz = -dir[2];
        double along = vx * ux + vy * uy + vz * uz;
        return new double[] {vx + (jumpPower - along) * ux, vy + (jumpPower - along) * uy, vz + (jumpPower - along) * uz};
    }

    /** True when the band is on and this world X is inside a rolling span (lap 2 or later). */
    public static boolean activeAt(int worldX) {
        if (!DungeonTrainCommonConfig.isUpsideDownEnabled()) return false;
        return activeAt(WorldGenCycle.fromConfig(), worldX);
    }

    public static boolean activeAt(WorldGenCycle cycle, int worldX) {
        if (cycle.runIndexAt(worldX) <= 0) return false;
        return cycle.upsideDownRollFraction(worldX) >= 0.0;
    }

    /** Roll angle at a (fractional) world X, 0 where gravity is normal. */
    public static double angleAt(double worldX) {
        if (!DungeonTrainCommonConfig.isUpsideDownEnabled()) return 0.0;
        return angleAt(WorldGenCycle.fromConfig(), worldX);
    }

    /** Roll angle at a fractional world X; smooth, since the cycle's fraction follows sub-block X. */
    public static double angleAt(WorldGenCycle cycle, double worldX) {
        int run = cycle.runIndexAt((int) Math.floor(worldX));
        if (run <= 0) return 0.0;
        return angle(run, cycle.upsideDownRollFraction(worldX));
    }

    /**
     * How much of the wind is cut at {@code worldX}: 1 across the whole rolling span, easing back to 0 over
     * {@link #WIND_RETURN_BLOCKS} after it, 0 on the first lap and everywhere else. A disabled band has no
     * upside-down slot in the cycle, so this is 0 there too.
     */
    public static double windCut(WorldGenCycle cycle, int worldX) {
        int run = cycle.runIndexAt(worldX);
        if (run <= 0) return 0.0;
        if (cycle.upsideDownRollFraction(worldX) >= 0.0) return 1.0;
        long after = cycle.upsideDownRollAfter(worldX);
        if (after < 0L) return 0.0;
        double blocks = (double) (after << Math.min(run, 30));
        return blocks >= WIND_RETURN_BLOCKS ? 0.0 : 1.0 - blocks / WIND_RETURN_BLOCKS;
    }
}

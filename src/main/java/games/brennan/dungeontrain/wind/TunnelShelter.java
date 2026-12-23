package games.brennan.dungeontrain.wind;

/**
 * Is a point in a tunnel dug through solid blocks? The frostbite's second shelter ({@link TrainExposure#enclosed}):
 * a carriage packed with moss or stone keeps the cold off anyone who has dug into it, even though a straight tunnel
 * leaves its two ends open and so never has a wall in all four directions.
 *
 * <p>A tunnel is full blocks within {@link #SIDE_REACH} on both sides at foot and head height, and it has to hold
 * where you stand and one block each way along it. That depth is what tells it from a doorway, whose frame is one
 * block thick, and from its own mouth. The sides may run along either horizontal axis.</p>
 *
 * <p>Runs against a {@link GroundExposure.Solidity} probe so it can be tested without a level.</p>
 */
final class TunnelShelter {

    /** How far to look for each side: room for a tunnel three wide, but not for a carriage's five-wide interior. */
    static final int SIDE_REACH = 2;
    /** Heights above the feet the sides must be at (the two blocks a standing player fills). */
    private static final double[] SIDE_ROWS = {0.3, 1.3};

    private TunnelShelter() {}

    /** True when {@code full} blocks make a tunnel around feet {@code (x, y, z)}, running along X or along Z. */
    static boolean inTunnel(GroundExposure.Solidity full, double x, double y, double z) {
        return runsAlong(full, x, y, z, 1, 0) || runsAlong(full, x, y, z, 0, 1);
    }

    /** Sides close at the feet and one block each way along {@code (alongX, alongZ)}. */
    private static boolean runsAlong(GroundExposure.Solidity full, double x, double y, double z, int alongX, int alongZ) {
        for (int along = -1; along <= 1; along++) {
            if (!sidesClose(full, x + alongX * along, y, z + alongZ * along, alongZ, alongX)) return false;
        }
        return true;
    }

    private static boolean sidesClose(GroundExposure.Solidity full, double x, double y, double z, int acrossX, int acrossZ) {
        for (double rise : SIDE_ROWS) {
            if (!sideToward(full, x, y + rise, z, acrossX, acrossZ)) return false;
            if (!sideToward(full, x, y + rise, z, -acrossX, -acrossZ)) return false;
        }
        return true;
    }

    /** Step 0 counts, so the end of a dead-end tunnel (solid straight ahead) is still inside it. */
    private static boolean sideToward(GroundExposure.Solidity full, double x, double y, double z, int dx, int dz) {
        for (int step = 0; step <= SIDE_REACH; step++) {
            if (full.solid(x + dx * step, y, z + dz * step)) return true;
        }
        return false;
    }
}

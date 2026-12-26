package games.brennan.dungeontrain.client.render;

/** When {@link CarriageAnimatedTextures} looks at the carriages again, and how much it may read. */
public final class CarriageTextureScanPlan {

    /** Client ticks between two looks at the carriages' blocks. */
    public static final int SCAN_INTERVAL_TICKS = 40;
    /** Most blocks read in one look, over all carriages. */
    public static final long BLOCK_BUDGET = 400_000L;

    private CarriageTextureScanPlan() {
    }

    /** True on the first tick and every {@link #SCAN_INTERVAL_TICKS} after the last look. */
    public static boolean scanDue(long tick, long lastScanTick) {
        return lastScanTick < 0 || tick - lastScanTick >= SCAN_INTERVAL_TICKS || tick < lastScanTick;
    }

    /** Blocks in an inclusive box; 0 for an empty or inverted one. */
    public static long volume(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        if (maxX < minX || maxY < minY || maxZ < minZ) {
            return 0L;
        }
        return (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
    }

    /** True if a box of {@code volume} blocks still fits after {@code used} blocks were read. */
    public static boolean fits(long used, long volume) {
        return volume > 0 && used + volume <= BLOCK_BUDGET;
    }
}

package games.brennan.dungeontrain.event;

import net.minecraft.util.Mth;

/**
 * Which block columns of a carriage's footprint {@code TrainTickEvents.sweepFootprint} reads this tick.
 *
 * <p>The train moves a tenth of a block per tick along the track, so between two ticks the only world
 * cells that newly fall inside a carriage's box are a thin slab at its leading face. Reading the whole
 * footprint every tick re-read ~1,800 cells per group to find them. The sweep now reads:</p>
 *
 * <ul>
 *   <li>the <b>edge</b> every tick: the columns between the box's old and new leading face (padded by
 *       one column, so a float landing on a cell centre cannot skip one);</li>
 *   <li>the <b>whole footprint</b> every {@link #FULL_PERIOD_TICKS} ticks, staggered per carriage, for
 *       what appears inside the box without the train moving onto it: a block placed or grown there,
 *       poured water, a column whose chunk was still loading, a write deferred at a chunk edge, a
 *       break the per-tick budget ran out before;</li>
 *   <li>the whole footprint at once whenever the move is not a plain small step along one axis, so a
 *       jump (lag catch-up, a rollback, a reload) can never leave cells unread.</li>
 * </ul>
 *
 * <p>Pure: no Minecraft state, unit-tested.</p>
 */
final class SweepWindow {

    /** Ticks between whole-footprint reads of one carriage. */
    static final int FULL_PERIOD_TICKS = 5;

    /** Longest single-tick move still read as an edge; anything longer is a jump. */
    static final double MAX_EDGE_STEP = 2.0;

    /** Movement below this, per axis, is treated as none (physics float noise). */
    static final double STILL_EPSILON = 0.01;

    private SweepWindow() {}

    /** A carriage's world box at one tick. */
    record Box(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {}

    /** Inclusive block-column range to read. Empty when {@code maxX < minX}. */
    record Columns(int minX, int maxX, int minZ, int maxZ) {
        static final Columns NONE = new Columns(0, -1, 0, -1);

        boolean isEmpty() {
            return maxX < minX || maxZ < minZ;
        }

        int count() {
            return isEmpty() ? 0 : (maxX - minX + 1) * (maxZ - minZ + 1);
        }
    }

    /** Whether this carriage's whole footprint is due this tick. Spread evenly across carriages. */
    static boolean fullDue(long gameTime, long shipId) {
        return Math.floorMod(gameTime + shipId, (long) FULL_PERIOD_TICKS) == 0;
    }

    /** Every column of the box. */
    static Columns full(Box now) {
        return new Columns(Mth.floor(now.minX()), Mth.floor(now.maxX()), Mth.floor(now.minZ()), Mth.floor(now.maxZ()));
    }

    /**
     * Columns to read given where the box was at the previous sweep ({@code before}, null if never
     * seen) and where it is now.
     */
    static Columns pick(Box before, Box now, boolean fullDue) {
        if (before == null || fullDue) return full(now);

        double dx = now.maxX() - before.maxX();
        double dy = now.maxY() - before.maxY();
        double dz = now.maxZ() - before.maxZ();
        // A box that changed size, or moved differently at its two ends, is not a plain translation.
        if (differs(now.minX() - before.minX(), dx)
            || differs(now.minY() - before.minY(), dy)
            || differs(now.minZ() - before.minZ(), dz)) {
            return full(now);
        }
        boolean movedX = Math.abs(dx) > STILL_EPSILON;
        boolean movedY = Math.abs(dy) > STILL_EPSILON;
        boolean movedZ = Math.abs(dz) > STILL_EPSILON;
        if (movedY || (movedX && movedZ)) return full(now);
        if (!movedX && !movedZ) return Columns.NONE;
        if (Math.abs(dx) > MAX_EDGE_STEP || Math.abs(dz) > MAX_EDGE_STEP) return full(now);

        Columns all = full(now);
        if (movedX) {
            return dx > 0
                ? new Columns(Math.max(all.minX(), Mth.floor(before.maxX() - 0.5)), all.maxX(), all.minZ(), all.maxZ())
                : new Columns(all.minX(), Math.min(all.maxX(), Mth.floor(before.minX() + 0.5)), all.minZ(), all.maxZ());
        }
        return dz > 0
            ? new Columns(all.minX(), all.maxX(), Math.max(all.minZ(), Mth.floor(before.maxZ() - 0.5)), all.maxZ())
            : new Columns(all.minX(), all.maxX(), all.minZ(), Math.min(all.maxZ(), Mth.floor(before.minZ() + 0.5)));
    }

    private static boolean differs(double a, double b) {
        return Math.abs(a - b) > STILL_EPSILON;
    }
}

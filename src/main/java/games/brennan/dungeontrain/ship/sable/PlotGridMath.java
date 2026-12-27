package games.brennan.dungeontrain.ship.sable;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/**
 * Where Sable puts its sub-levels, worked out from the plot grid's occupancy without
 * touching Sable: the same walk as {@code SubLevelContainer.getFirstEmptyPlot} (x outer, z inner,
 * index {@code x + (z << logSideLength)}), and the centre chunk a plot's blocks are assembled
 * around ({@code (origin + local) << logPlotSize}, plus half a plot).
 *
 * <p>Bytecode-verified against {@code sable-2.0.6+mc1.21.1}. Re-verify on a {@code sable_version}
 * bump; a wrong answer here only means a read-ahead of the wrong chunks, never a wrong block.</p>
 */
public final class PlotGridMath {

    private PlotGridMath() {}

    /** A plot's place in the grid, in plots from the grid's origin. */
    public record LocalPlot(int x, int z) {}

    /**
     * Every plot, in the order Sable hands them out, up to and including the {@code freeCount}-th
     * free one: the plots in use, the gaps between them, and the next free ones. A gap is the
     * first plot Sable reuses, and a plot in use may be emptied and refilled within one tick.
     */
    public static List<LocalPlot> throughNextFree(BitSet occupancy, int logSideLength, int freeCount) {
        List<LocalPlot> plots = new ArrayList<>();
        if (freeCount <= 0) return plots;
        int side = 1 << logSideLength;
        int free = 0;
        for (int x = 0; x < side; x++) {
            for (int z = 0; z < side; z++) {
                plots.add(new LocalPlot(x, z));
                if (!occupancy.get(x + (z << logSideLength)) && ++free == freeCount) return plots;
            }
        }
        return plots;
    }

    /** One chunk coordinate of a plot's centre, from its place on that axis. */
    public static int centreChunk(int origin, int local, int logPlotSize) {
        return ((origin + local) << logPlotSize) + (1 << (logPlotSize - 1));
    }
}

package games.brennan.dungeontrain.ship.sable;

import org.junit.jupiter.api.Test;

import java.util.BitSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlotGridMathTest {

    @Test
    void plotsComeInSablesOrderThroughTheFreeOnesAskedFor() {
        // Side 4: index = x + (z << 2). Sable walks x outer, z inner.
        BitSet occupancy = new BitSet();
        occupancy.set(0);          // (0,0)
        occupancy.set(4);          // (0,1)
        occupancy.set(12);         // (0,3)
        List<PlotGridMath.LocalPlot> plots = PlotGridMath.throughNextFree(occupancy, 2, 3);
        assertEquals(List.of(
            new PlotGridMath.LocalPlot(0, 0), new PlotGridMath.LocalPlot(0, 1),
            new PlotGridMath.LocalPlot(0, 2),             // free, a gap Sable reuses first
            new PlotGridMath.LocalPlot(0, 3),
            new PlotGridMath.LocalPlot(1, 0),             // free
            new PlotGridMath.LocalPlot(1, 1)), plots);    // free, the third and last asked for
    }

    @Test
    void anEmptyGridGivesJustTheFreePlotsAskedFor() {
        assertEquals(List.of(new PlotGridMath.LocalPlot(0, 0), new PlotGridMath.LocalPlot(0, 1)),
            PlotGridMath.throughNextFree(new BitSet(), 2, 2));
    }

    @Test
    void aFullGridGivesEveryPlotAndStops() {
        BitSet occupancy = new BitSet();
        occupancy.set(0, 16);
        assertEquals(16, PlotGridMath.throughNextFree(occupancy, 2, 3).size());
    }

    @Test
    void askingForNoneGivesNone() {
        assertTrue(PlotGridMath.throughNextFree(new BitSet(), 2, 0).isEmpty());
    }

    @Test
    void centreChunkMatchesWhereCarriagesAreStamped() {
        // Player logs: groups are stamped at block x = 20481020..20481046 in plot 0 and
        // z = 20483078 in plot 1, with Sable's defaults (origin 10000 plots, 128-chunk plots).
        assertEquals(20481024 >> 4, PlotGridMath.centreChunk(10000, 0, 7));
        assertEquals((20481024 + 2048) >> 4, PlotGridMath.centreChunk(10000, 1, 7));
    }
}

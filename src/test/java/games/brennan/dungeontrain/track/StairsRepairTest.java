package games.brennan.dungeontrain.track;

import games.brennan.dungeontrain.world.StairsLocationData.Box;
import games.brennan.dungeontrain.world.StairsLocationData.Kind;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which chunks put a staircase back, and which recorded boxes are staircases. */
final class StairsRepairTest {

    /** The default corridor: bed at y 76, z 0..6. */
    private static final TrackGeometry G = new TrackGeometry(76, 77, 0, 6);
    /** The staircase the tunnel mouth at X=3358 buried. */
    private static final Box NEAR_SIDE = new Box(3357, 61, -3, 3359, 78, -1, Kind.PILLAR_STAIRS);
    private static final Box FAR_SIDE = new Box(431, 72, 7, 433, 78, 9, Kind.PILLAR_STAIRS);

    @Test
    @DisplayName("The rows a chunk could write to the stairs from run the repair, and no others")
    void rows() {
        assertFalse(StairsRepair.rowReaches(-3, G));
        for (int z = -2; z <= 1; z++) assertTrue(StairsRepair.rowReaches(z, G), "row " + z);
        assertFalse(StairsRepair.rowReaches(2, G));
        // The widest corridor pushes its far stairs into row 2, so row 3 can write to them.
        assertTrue(StairsRepair.rowReaches(3, new TrackGeometry(76, 77, 0, 31)));
    }

    @Test
    @DisplayName("Pillar staircases on both sides are known, platforms and tunnel shafts are not")
    void pillarColumns() {
        assertTrue(StairsRepair.isPillarColumn(NEAR_SIDE, G));
        assertTrue(StairsRepair.isPillarColumn(FAR_SIDE, G));
        assertFalse(StairsRepair.isPillarColumn(new Box(3355, 78, -3, 3361, 81, -1, Kind.PILLAR_STAIRS), G), "platform");
        assertFalse(StairsRepair.isPillarColumn(new Box(5949, 78, -4, 5951, 105, -2, Kind.TUNNEL_STAIRS), G), "shaft");
    }

    @Test
    @DisplayName("A repair keeps to the chunks beside it, and covers the headroom")
    void clippedToWindow() {
        BoundingBox column = StairsRepair.columnOf(NEAR_SIDE);
        assertEquals(new BoundingBox(3357, 61, -3, 3359, 80, -1), column);
        // Its own chunk is 209. The chunk two further on may write from x 3360: nothing here.
        assertEquals(column, TrackGenerator.intersect(column, StairsRepair.window(210, 0, -64, 319)));
        assertNull(TrackGenerator.intersect(column, StairsRepair.window(211, 0, -64, 319)));
        assertEquals(column, TrackGenerator.intersect(column, StairsRepair.window(209, -2, -64, 319)));
        assertNull(TrackGenerator.intersect(column, StairsRepair.window(209, -3, -64, 319)));
    }
}

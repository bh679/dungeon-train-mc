package games.brennan.dungeontrain.client.constellation;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConstellationBlockTearTest {

    private static ConstellationOcclusion.Hidden at(UUID sub, int x, int y, int z) {
        return new ConstellationOcclusion.Hidden(sub, BlockPos.asLong(x, y, z));
    }

    private static Map<ConstellationOcclusion.Hidden, Float> whole(ConstellationOcclusion.Hidden... blocks) {
        Map<ConstellationOcclusion.Hidden, Float> m = new HashMap<>();
        for (ConstellationOcclusion.Hidden h : blocks) m.put(h, 1f);
        return m;
    }

    private static ConstellationBlockTear.Edge find(List<ConstellationBlockTear.Edge> edges, int x, int y, int z, int axis) {
        for (ConstellationBlockTear.Edge e : edges) {
            if (e.x() == x && e.y() == y && e.z() == z && e.axis() == axis) return e;
        }
        return null;
    }

    @Test
    void oneBlockHasTwelveEdges() {
        List<ConstellationBlockTear.Edge> edges = ConstellationBlockTear.edges(whole(at(null, 3, 4, 5)));
        assertEquals(12, edges.size());
        Set<String> keys = new HashSet<>();
        for (ConstellationBlockTear.Edge e : edges) keys.add(e.x() + "," + e.y() + "," + e.z() + "/" + e.axis());
        assertEquals(12, keys.size(), "each edge once");
        for (ConstellationBlockTear.Edge e : edges) assertEquals(1, Integer.bitCount(e.around()));
    }

    @Test
    void twoBlocksSideBySideShareTheirFourCommonEdges() {
        List<ConstellationBlockTear.Edge> edges = ConstellationBlockTear.edges(whole(at(null, 0, 0, 0), at(null, 1, 0, 0)));
        assertEquals(20, edges.size(), "24 less the 4 they share");
        ConstellationBlockTear.Edge shared = find(edges, 1, 0, 0, 1);
        assertNotNull(shared);
        assertEquals(2, Integer.bitCount(shared.around()));
    }

    @Test
    void anEdgeHiddenAllRoundIsBuried() {
        // 2x2x2: the three edges through its middle corner have hidden cells on all four sides
        Map<ConstellationOcclusion.Hidden, Float> m = new HashMap<>();
        for (int x = 0; x < 2; x++) for (int y = 0; y < 2; y++) for (int z = 0; z < 2; z++) m.put(at(null, x, y, z), 1f);
        List<ConstellationBlockTear.Edge> edges = ConstellationBlockTear.edges(m);
        assertNull(find(edges, 1, 1, 0, 2));
        assertNull(find(edges, 1, 0, 1, 1));
        assertNull(find(edges, 0, 1, 1, 0));
        assertNotNull(find(edges, 0, 0, 0, 0));
    }

    @Test
    void carriageAndWorldBlocksNeverShareAnEdge() {
        UUID carriage = UUID.randomUUID();
        List<ConstellationBlockTear.Edge> edges = ConstellationBlockTear.edges(whole(at(null, 0, 0, 0), at(carriage, 1, 0, 0)));
        assertEquals(24, edges.size());
    }

    @Test
    void anEdgeTakesTheMostHiddenLevelRoundIt() {
        Map<ConstellationOcclusion.Hidden, Float> m = Map.of(at(null, 0, 0, 0), 0.25f, at(null, 1, 0, 0), 0.75f);
        assertEquals(0.75f, find(ConstellationBlockTear.edges(m), 1, 0, 0, 1).level(), 1e-6f);
        assertTrue(ConstellationBlockTear.edges(Map.of(at(null, 0, 0, 0), 0f)).isEmpty(), "not hidden at all: no edges");
    }

    @Test
    void oneBlockSeenFromACornerHasSixOutlineEdges() {
        List<ConstellationBlockTear.Edge> edges = ConstellationBlockTear.edges(whole(at(null, 0, 0, 0)));
        int outline = 0;
        for (ConstellationBlockTear.Edge e : edges) if (ConstellationBlockTear.outline(e, 5.3, 4.1, 6.7) != null) outline++;
        assertEquals(6, outline);
    }

    @Test
    void outwardPointsAwayFromTheBlock() {
        // the vertical edge at x=1, z=0 of block (0,0,0), seen square-on to its +x face
        ConstellationBlockTear.Edge e = find(ConstellationBlockTear.edges(whole(at(null, 0, 0, 0))), 1, 0, 0, 1);
        int[] out = ConstellationBlockTear.outline(e, 3.0, 0.5, 0.5);
        assertNotNull(out);
        // out is the empty cell at +x, -z: on screen, -z, away from the block
        assertArrayEquals(new int[] {1, -1}, out);
        // seen across the corner, both faces show: the edge is inside the outline
        assertNull(ConstellationBlockTear.outline(e, 3.0, 0.5, -4.0));
    }

    @Test
    void anEdgeInsideAFlatFloorIsNeverOnTheOutline() {
        List<ConstellationBlockTear.Edge> edges = ConstellationBlockTear.edges(whole(at(null, 0, 0, 0), at(null, 1, 0, 0)));
        // the top edge between the two, seen from above: the eye's ray goes into hidden blocks both sides
        assertNull(ConstellationBlockTear.outline(find(edges, 1, 1, 0, 2), 1.4, 6.0, 0.3));
    }

    @Test
    void anEdgeBetweenDiagonalBlocksIsNotOnTheOutline() {
        // hidden on both sides of the eye's ray: the cut carries on across it
        List<ConstellationBlockTear.Edge> edges = ConstellationBlockTear.edges(whole(at(null, 0, 0, 0), at(null, 1, 0, -1)));
        ConstellationBlockTear.Edge e = find(edges, 1, 0, 0, 1);
        assertNull(ConstellationBlockTear.outline(e, 3.0, 0.5, 0.5));
    }

    @Test
    void levelWithAFaceIsNotAnOutline() {
        ConstellationBlockTear.Edge e = find(ConstellationBlockTear.edges(whole(at(null, 0, 0, 0))), 1, 0, 0, 1);
        assertNull(ConstellationBlockTear.outline(e, 1.0, 0.5, -4.0));
    }

    @Test
    void sparksHugTheLine() {
        int near = 0, far = 0;
        float[] buf = new float[3 * ConstellationBlockTear.SPOTS * ConstellationBlockTear.LANES];
        for (int seed = 0; seed < 200; seed++) {
            for (double t = 0; t < 2; t += 0.1) {
                int end = ConstellationBlockTear.sparks(seed, t, ConstellationCrack.Flow.STILL, buf, 0, buf.length);
                for (int k = 0; k < end; k += 3) {
                    float out = buf[k + 1];
                    assertTrue(out >= 0f, "never into the cut");
                    assertTrue(buf[k] >= 0f && buf[k] <= 1f, "on the edge");
                    if (out < 1.5f) near++;
                    else far++;
                }
            }
        }
        assertTrue(near > 4 * far, "most sparks on the line: " + near + " near, " + far + " far");
        assertTrue(far > 0, "a few further out");
    }

    @Test
    void sparksStayInsideTheBandWhenFlowing() {
        float[] buf = new float[3 * ConstellationBlockTear.SPOTS * ConstellationBlockTear.LANES];
        float most = (ConstellationBlockTear.LANES - 1) * ConstellationBlockTear.LANE + ConstellationBlockTear.TRAVEL / 2f;
        for (int seed = 0; seed < 50; seed++) {
            int end = ConstellationBlockTear.sparks(seed, seed * 0.37, ConstellationCrack.Flow.OUTWARD, buf, 0, buf.length);
            for (int k = 0; k < end; k += 3) {
                assertTrue(buf[k + 1] <= most + 1e-4f);
                assertTrue(buf[k + 2] >= 0f && buf[k + 2] <= 1f);
            }
        }
    }

    @Test
    void sparksAreTheSameForTheSameEdgeAndTime() {
        float[] a = new float[600], b = new float[600];
        int ea = ConstellationBlockTear.sparks(42, 1.25, ConstellationCrack.Flow.STILL, a, 0, a.length);
        int eb = ConstellationBlockTear.sparks(42, 1.25, ConstellationCrack.Flow.STILL, b, 0, b.length);
        assertEquals(ea, eb);
        assertArrayEquals(java.util.Arrays.copyOf(a, ea), java.util.Arrays.copyOf(b, eb));
    }

    @Test
    void sparksStopAtTheLimit() {
        float[] buf = new float[600];
        int end = ConstellationBlockTear.sparks(7, 0.5, ConstellationCrack.Flow.STILL, buf, 0, 9);
        assertTrue(end <= 9);
        assertEquals(0, end % 3);
    }

    @Test
    void edgesAreListedAgainOnlyWhenTheLevelsChange() {
        Map<ConstellationOcclusion.Hidden, Float> m = whole(at(null, 0, 0, 0));
        List<ConstellationBlockTear.Edge> first = ConstellationBlockTear.edgesOf(m);
        assertTrue(first == ConstellationBlockTear.edgesOf(m));
        assertFalse(first == ConstellationBlockTear.edgesOf(whole(at(null, 0, 0, 0))));
    }
}

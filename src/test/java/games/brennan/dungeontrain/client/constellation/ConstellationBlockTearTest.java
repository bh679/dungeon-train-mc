package games.brennan.dungeontrain.client.constellation;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConstellationBlockTearTest {

    private static ConstellationOcclusion.Hidden at(UUID sub, int x, int y, int z) {
        return new ConstellationOcclusion.Hidden(sub, BlockPos.asLong(x, y, z));
    }

    private static final ConstellationBlockTear.Solids AIR = sub -> (x, y, z) -> false;

    /** Solid wherever {@code cells} ({@code {x, y, z}}) say, in every grid. */
    private static ConstellationBlockTear.Solids solid(int[]... cells) {
        Set<Long> set = new HashSet<>();
        for (int[] c : cells) set.add(BlockPos.asLong(c[0], c[1], c[2]));
        return sub -> (x, y, z) -> set.contains(BlockPos.asLong(x, y, z));
    }

    private static List<ConstellationBlockTear.Edge> edges(ConstellationOcclusion.Hidden... blocks) {
        return edges(AIR, blocks);
    }

    private static List<ConstellationBlockTear.Edge> edges(ConstellationBlockTear.Solids solids,
                                                           ConstellationOcclusion.Hidden... blocks) {
        return ConstellationBlockTear.edges(Set.of(blocks), solids);
    }

    private static ConstellationBlockTear.Edge find(List<ConstellationBlockTear.Edge> edges, int x, int y, int z, int axis) {
        for (ConstellationBlockTear.Edge e : edges) {
            if (e.x() == x && e.y() == y && e.z() == z && e.axis() == axis) return e;
        }
        return null;
    }

    @Test
    void oneBlockHasTwelveEdges() {
        List<ConstellationBlockTear.Edge> edges = edges(at(null, 3, 4, 5));
        assertEquals(12, edges.size());
        Set<String> keys = new HashSet<>();
        for (ConstellationBlockTear.Edge e : edges) keys.add(e.x() + "," + e.y() + "," + e.z() + "/" + e.axis());
        assertEquals(12, keys.size(), "each edge once");
        for (ConstellationBlockTear.Edge e : edges) assertEquals(1, Integer.bitCount(e.around()));
    }

    @Test
    void twoBlocksSideBySideShareTheirFourCommonEdges() {
        List<ConstellationBlockTear.Edge> edges = edges(at(null, 0, 0, 0), at(null, 1, 0, 0));
        assertEquals(20, edges.size(), "24 less the 4 they share");
        assertEquals(2, Integer.bitCount(find(edges, 1, 0, 0, 1).around()));
    }

    @Test
    void anEdgeHiddenAllRoundIsBuried() {
        // 2x2x2: the three edges through its middle corner have hidden cells on all four sides
        java.util.List<ConstellationOcclusion.Hidden> cube = new java.util.ArrayList<>();
        for (int x = 0; x < 2; x++) for (int y = 0; y < 2; y++) for (int z = 0; z < 2; z++) cube.add(at(null, x, y, z));
        List<ConstellationBlockTear.Edge> edges = edges(cube.toArray(new ConstellationOcclusion.Hidden[0]));
        assertNull(find(edges, 1, 1, 0, 2));
        assertNull(find(edges, 1, 0, 1, 1));
        assertNull(find(edges, 0, 1, 1, 0));
        assertNotNull(find(edges, 0, 0, 0, 0));
    }

    @Test
    void carriageAndWorldBlocksNeverShareAnEdge() {
        assertEquals(24, edges(at(null, 0, 0, 0), at(UUID.randomUUID(), 1, 0, 0)).size());
    }

    @Test
    void solidNeighboursAreRecorded() {
        // the edge along x at (0, 0, 0): its cells are y -1..0 by z -1..0; the block is (+y, +z)
        ConstellationBlockTear.Edge e = find(edges(solid(new int[] {0, -1, 0}), at(null, 0, 0, 0)), 0, 0, 0, 0);
        assertEquals(0b1000, e.around());
        assertEquals(0b0100, e.solid(), "the cell below the block");
    }

    @Test
    void oneBlockInOpenAirSeenFromACornerHasSixOutlineEdges() {
        List<ConstellationBlockTear.Edge> edges = edges(at(null, 0, 0, 0));
        int outline = 0;
        for (ConstellationBlockTear.Edge e : edges) if (ConstellationBlockTear.outline(e, 5.3, 4.1, 6.7) != null) outline++;
        assertEquals(6, outline);
    }

    @Test
    void outwardPointsAwayFromTheBlock() {
        // the vertical edge at x=1, z=0 of block (0,0,0), seen square-on to its +x face
        ConstellationBlockTear.Edge e = find(edges(at(null, 0, 0, 0)), 1, 0, 0, 1);
        // out is the empty cell at +x, -z: on screen, -z, away from the block
        assertArrayEquals(new int[] {1, -1}, ConstellationBlockTear.outline(e, 3.0, 0.5, 0.5));
        // seen across the corner, both faces show: the edge is inside the cut
        assertNull(ConstellationBlockTear.outline(e, 3.0, 0.5, -4.0));
        // level with a face: none
        assertNull(ConstellationBlockTear.outline(e, 1.0, 0.5, -4.0));
    }

    @Test
    void theNearEdgeOfAHoleInACeilingIsOnTheOutline() {
        // looking up at a hidden ceiling block from below and in front: past its near bottom edge, the
        // ceiling beside it shows
        ConstellationBlockTear.Edge e = find(edges(solid(new int[] {0, 10, -1}), at(null, 0, 10, 0)), 0, 10, 0, 0);
        assertArrayEquals(new int[] {1, -1}, ConstellationBlockTear.outline(e, 0.5, 0.0, -6.0));
    }

    @Test
    void aSeamInAHiddenCeilingIsNotOnTheOutline() {
        List<ConstellationBlockTear.Edge> edges = edges(at(null, 0, 10, 0), at(null, 1, 10, 0));
        assertNull(ConstellationBlockTear.outline(find(edges, 1, 10, 0, 2), 1.4, 0.0, 0.3));
        // but a shown block hanging under one side of it cuts the hidden ceiling off there
        edges = edges(solid(new int[] {0, 9, 0}), at(null, 0, 10, 0), at(null, 1, 10, 0));
        assertNotNull(ConstellationBlockTear.outline(find(edges, 1, 10, 0, 2), 1.4, 0.0, 0.3));
    }

    @Test
    void anEdgeBehindAShownBlockIsNotOnTheOutline() {
        // the far vertical edge of block (0,0,0), at its +x +z corner, with a shown block between it and the eye
        ConstellationBlockTear.Edge e = find(edges(solid(new int[] {1, 0, 1}), at(null, 0, 0, 0)), 1, 0, 1, 1);
        assertNull(ConstellationBlockTear.outline(e, 3.0, 0.5, 3.0));
    }

    @Test
    void anEdgeBetweenDiagonalBlocksIsNotOnTheOutline() {
        List<ConstellationBlockTear.Edge> edges = edges(at(null, 0, 0, 0), at(null, 1, 0, -1));
        assertNull(ConstellationBlockTear.outline(find(edges, 1, 0, 0, 1), 3.0, 0.5, 0.5));
    }

    @Test
    void anEdgeTakesTheMostHiddenLevelRoundIt() {
        ConstellationOcclusion.Hidden a = at(null, 0, 0, 0), b = at(null, 1, 0, 0);
        ConstellationBlockTear.Edge shared = find(edges(a, b), 1, 0, 0, 1);
        assertEquals(0.75f, ConstellationBlockTear.levelOf(shared, Map.of(a, 0.25f, b, 0.75f)), 1e-6f);
        assertEquals(0f, ConstellationBlockTear.levelOf(shared, Map.of()), 1e-6f);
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
    void edgesAreListedAgainOnlyWhenTheBlocksChange() {
        ConstellationOcclusion.Hidden a = at(null, 50, 0, 0);
        List<ConstellationBlockTear.Edge> first = ConstellationBlockTear.edgesOf(Map.of(a, 0.3f), AIR);
        assertSame(first, ConstellationBlockTear.edgesOf(Map.of(a, 0.6f), AIR), "only fading: the same list");
        assertNotSame(first, ConstellationBlockTear.edgesOf(Map.of(a, 0.6f, at(null, 51, 0, 0), 0.1f), AIR));
    }
}

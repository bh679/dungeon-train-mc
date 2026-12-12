package games.brennan.dungeontrain.client.perks;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PointsGraphTest {

    @Test
    @DisplayName("a few blocks share the width")
    void blocksShareWidth() {
        PointsGraph.Layout l = new PointsGraph(1, 2, 1, 3).layout(43);
        assertFalse(l.bar());
        assertEquals(4, l.segments());
        assertEquals(10, l.segmentWidth());
        assertFalse(l.plus());
    }

    @Test
    @DisplayName("past twenty blocks: twenty and a plus")
    void twentyAndPlus() {
        PointsGraph.Layout l = new PointsGraph(5, 30, 1, 35).layout(300);
        assertFalse(l.bar());
        assertEquals(PointsGraph.MAX_SEGMENTS, l.segments());
        assertTrue(l.plus());
    }

    @Test
    @DisplayName("twenty filled, or blocks too thin: a progress bar")
    void barWhenFullOrThin() {
        assertTrue(new PointsGraph(20, 5, 0, 25).layout(300).bar());
        assertTrue(new PointsGraph(2, 15, 0, 17).layout(40).bar());
        assertFalse(new PointsGraph(19, 1, 0, 20).layout(300).bar());
    }

    @Test
    @DisplayName("clicks land on the block under them, not the gaps")
    void hits() {
        PointsGraph g = new PointsGraph(1, 2, 1, 3); // 10 px blocks, 1 px gaps
        assertEquals(PointsGraph.Kind.FILLED, g.at(43, 4));
        assertNull(g.at(43, 10.5));
        assertEquals(PointsGraph.Kind.OPEN, g.at(43, 12));
        assertEquals(PointsGraph.Kind.OPEN, g.at(43, 25));
        assertEquals(PointsGraph.Kind.LOCKED, g.at(43, 38));
        assertNull(g.at(43, 60));
        assertNull(new PointsGraph(20, 5, 0, 25).at(300, 5), "a bar has no blocks");
    }

    @Test
    @DisplayName("a perk's fives are moons at the left; its blocks are the five being filled and the next unlock")
    void perkMoons() {
        PointsGraph g = PointsGraph.forPerk(18, 27, 1); // 5 moons (3 full), a ring of 5 (3 filled), 1 next
        assertEquals(5, g.moonCount());
        assertEquals(3, g.filled);
        PointsGraph.Layout l = g.layout(200, 7);
        assertFalse(l.bar());
        assertEquals(6, l.segments());
        assertEquals(5 * (7 + PointsGraph.MOON_GAP), l.moonsW());
        assertEquals(0, PointsGraph.forPerk(3, 5, 1).moonCount());
        assertEquals(4, PointsGraph.forPerk(58, 70, 1).moonCount(), "1 big + 3 small moons");
    }

    @Test
    @DisplayName("moons and blocks hit and preview the points they stand for")
    void perkMoonHits() {
        PointsGraph g = PointsGraph.forPerk(18, 27, 1);
        assertEquals(PointsGraph.Kind.FILLED, g.at(200, 7, 3)); // moon 0, full
        assertEquals(0, g.indexAt(200, 7, 3));
        assertNull(g.at(200, 7, 8), "the gap after a moon");
        assertEquals(3, g.indexAt(200, 7, 3 * 9 + 3));
        assertEquals(PointsGraph.Kind.OPEN, g.at(200, 7, 3 * 9 + 3), "moon 3 is not yet full");
        assertEquals(5, g.pointsAt(0));
        assertEquals(20, g.pointsAt(3));
        assertEquals(16, g.pointsAt(5), "first block: 3 full moons and 1");
        assertTrue(g.holdsPoints(200, 7, 9));
        assertFalse(g.holdsPoints(200, 7, 10), "the next unlock holds none");
        PointsGraph big = PointsGraph.forPerk(58, 70, 1);
        assertEquals(50, big.pointsAt(0));
        assertEquals(55, big.pointsAt(1));
        assertEquals(59, big.pointsAt(4 + 3), "block 4: a star, a moon and 4");
        PointsGraph reported = PointsGraph.forPerk(9, 100, 1);
        assertEquals(10, reported.moonCount(), "1 star and 9 moons");
        assertEquals(4, reported.filled, "9 points: a moon and 4 blocks");
        assertEquals(PointsGraph.Kind.FILLED, reported.at(300, 7, 11 + 3), "moon 0 is full");
        assertTrue(big.layout(300, 7).moonsW() > 4 * (7 + PointsGraph.MOON_GAP), "a big moon is wider");
    }
}

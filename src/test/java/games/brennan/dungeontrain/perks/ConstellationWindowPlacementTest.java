package games.brennan.dungeontrain.perks;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConstellationWindowPlacementTest {

    /** Cells below the feet that are empty, by depth (1 = just under the feet). */
    private static int drop(Set<Integer> empty) {
        return ConstellationWindowPlacement.settleDrop(empty::contains, ConstellationWindowPlacement.SETTLE);
    }

    @Test
    void standingOnTheFloorStaysAtTheFeet() {
        assertEquals(0, drop(Set.of()));
    }

    @Test
    void onTheEdgeOfABlockDropsToTheFloorInFront() {
        // feet over the open space in front of a chest: one empty cell, then the carpet's cell
        assertEquals(1, drop(Set.of(1)));
    }

    @Test
    void dropsAsFarAsTheReach() {
        assertEquals(3, drop(Set.of(1, 2, 3)));
    }

    @Test
    void noFloorWithinReachStaysAtTheFeet() {
        // off the train, over a drop: the feet, as before
        assertEquals(0, drop(Set.of(1, 2, 3, 4)));
        assertEquals(0, drop(Set.of(1, 2, 3, 4, 5, 6)));
    }

    @Test
    void shortBlocksTakeTheCarpetOnTop() {
        assertTrue(ConstellationWindowPlacement.sitsOnTop(1.0 / 16, true), "carpet");
        assertTrue(ConstellationWindowPlacement.sitsOnTop(0.5, true), "slab");
        assertTrue(ConstellationWindowPlacement.sitsOnTop(1.0 / 16, false), "pressure plate");
        assertFalse(ConstellationWindowPlacement.sitsOnTop(0.5, false), "tall thing you walk through");
        assertFalse(ConstellationWindowPlacement.sitsOnTop(1.0, true), "full block");
        assertFalse(ConstellationWindowPlacement.sitsOnTop(0, false), "nothing");
    }
}

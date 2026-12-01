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

    @Test
    void theCarpetCountsA2x2SquareCentredOnIt() {
        net.minecraft.world.phys.AABB cell = new net.minecraft.world.phys.AABB(0, 64, 0, 1, 65, 1);
        // a body (0.6 wide) whose near side is 0.4 past the carpet's edge: still in
        assertTrue(ConstellationWindowPlacement.reachOf(body(1.7, 0.5)).intersects(cell));
        // 0.6 past: out
        assertFalse(ConstellationWindowPlacement.reachOf(body(1.9, 0.5)).intersects(cell));
        // the same on the other axis and side
        assertTrue(ConstellationWindowPlacement.reachOf(body(0.5, -0.7)).intersects(cell));
        assertFalse(ConstellationWindowPlacement.reachOf(body(0.5, -0.9)).intersects(cell));
        // no reach up or down: a body a block above stays out
        assertFalse(ConstellationWindowPlacement.reachOf(body(0.5, 0.5).move(0, 1.01, 0)).intersects(cell));
    }

    /** A standing player's box with its feet centre at {@code (x, 64, z)}. */
    private static net.minecraft.world.phys.AABB body(double x, double z) {
        return new net.minecraft.world.phys.AABB(x - 0.3, 64, z - 0.3, x + 0.3, 65.8, z + 0.3);
    }
}

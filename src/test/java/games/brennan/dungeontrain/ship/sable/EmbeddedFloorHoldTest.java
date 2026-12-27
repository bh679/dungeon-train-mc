package games.brennan.dungeontrain.ship.sable;

import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EmbeddedFloorHoldTest {

    private static final double FALL = -0.0784;
    private static final AABB FLOOR = new AABB(0, 63, 0, 1, 64, 1);
    private static final AABB RETURNED_BLOCK = new AABB(0, 64, 0, 1, 65, 1);
    private static final AABB HEAD_BLOCK = new AABB(0, 65, 0, 1, 66, 1);

    private static AABB player(double x, double feetY, double z) {
        return new AABB(x - 0.3, feetY, z - 0.3, x + 0.3, feetY + 1.8, z + 0.3);
    }

    @Test
    void holdsWhenABlockReturnsAroundTheFeet() {
        assertEquals(0.0, EmbeddedFloorHold.hold(player(0.65, 64, 0.5), FALL, List.of(FLOOR, RETURNED_BLOCK)), 1e-9);
    }

    @Test
    void holdsWhenABlockReturnsAroundTheHead() {
        assertEquals(0.0, EmbeddedFloorHold.hold(player(0.65, 64, 0.5), FALL, List.of(FLOOR, HEAD_BLOCK)), 1e-9);
    }

    @Test
    void holdsOnASlabFloor() {
        AABB slab = new AABB(0, 63, 0, 1, 63.5, 1);
        assertEquals(0.0, EmbeddedFloorHold.hold(player(0.5, 63.5, 0.5), FALL, List.of(slab, HEAD_BLOCK.move(0, -1, 0))), 1e-9);
    }

    @Test
    void landsOnTheFloorInsteadOfCrossingIt() {
        assertEquals(-0.3, EmbeddedFloorHold.hold(player(0.5, 64.3, 0.5), -0.9, List.of(FLOOR, HEAD_BLOCK)), 1e-9);
    }

    @Test
    void leavesAFallAloneWhenNothingIsInsideThePlayer() {
        assertEquals(FALL, EmbeddedFloorHold.hold(player(0.5, 64, 0.5), FALL, List.of(FLOOR)));
    }

    @Test
    void touchingAWallIsNotBeingInsideIt() {
        AABB wall = new AABB(1, 64, 0, 2, 66, 1);
        assertEquals(FALL, EmbeddedFloorHold.hold(player(0.75, 64, 0.5), FALL, List.of(FLOOR, wall)));
    }

    @Test
    void fallsWhenThereIsNoFloor() {
        assertEquals(FALL, EmbeddedFloorHold.hold(player(0.5, 64, 0.5), FALL, List.of(HEAD_BLOCK)));
    }

    @Test
    void aFloorOnlyBrushedSidewaysDoesNotHold() {
        assertEquals(FALL, EmbeddedFloorHold.hold(player(-0.295, 64, 0.5), FALL,
                List.of(FLOOR, HEAD_BLOCK.move(-1, 0, 0))));
    }

    @Test
    void leavesJumpsAlone() {
        assertEquals(0.42, EmbeddedFloorHold.hold(player(0.5, 64, 0.5), 0.42, List.of(FLOOR, RETURNED_BLOCK)));
    }

    @Test
    void neverPullsSomeoneUpWhoIsAlreadyBelowTheFloor() {
        assertEquals(FALL, EmbeddedFloorHold.hold(player(0.5, 63.6, 0.5), FALL, List.of(FLOOR, RETURNED_BLOCK)));
    }
}

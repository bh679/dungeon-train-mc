package games.brennan.dungeontrain.portal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** The half turn between two worlds' views of one live room. */
class PortalLiveTurnTest {

    private static final PortalLiveTurn TURN = new PortalLiveTurn(15, 13);

    @Test
    @DisplayName("A point turns about the room's centre and keeps its height")
    void pointTurns() {
        assertEquals(new PortalLiveTurn.Point(15, 3.5, 13), TURN.turn(0, 3.5, 0));
        assertEquals(new PortalLiveTurn.Point(12.75, 1, 2.5), TURN.turn(2.25, 1, 10.5));
        // The centre is the one point both worlds agree on.
        assertEquals(new PortalLiveTurn.Point(7.5, 1, 6.5), TURN.turn(7.5, 1, 6.5));
    }

    @Test
    @DisplayName("A point in my entry hallway lands in the other world's exit hallway")
    void hallwayPointsTurn() {
        // Three blocks before the room on my side is three blocks past it on theirs.
        assertEquals(new PortalLiveTurn.Point(18, 1, 6.5), TURN.turn(-3, 1, 6.5));
        assertEquals(new PortalLiveTurn.Point(-4.5, 2, 7), TURN.turn(19.5, 2, 6));
    }

    @Test
    @DisplayName("A cell turns onto the cell opposite, not onto its own turned corner")
    void cellTurns() {
        assertEquals(new PortalLiveTurn.Cell(14, 0, 12), TURN.turnCell(0, 0, 0));
        assertEquals(new PortalLiveTurn.Cell(10, 4, 3), TURN.turnCell(4, 4, 9));
        assertEquals(new PortalLiveTurn.Cell(7, 1, 6), TURN.turnCell(7, 1, 6));
        // A cell and the point at its middle agree about where they went.
        PortalLiveTurn.Cell cell = TURN.turnCell(2, 1, 10);
        PortalLiveTurn.Point middle = TURN.turn(2.5, 1.5, 10.5);
        assertEquals(cell.x() + 0.5, middle.x());
        assertEquals(cell.z() + 0.5, middle.z());
    }

    @Test
    @DisplayName("Yaw gains half a circle and stays in range")
    void yawTurns() {
        assertEquals(-180f, PortalLiveTurn.turnYaw(0f));
        assertEquals(0f, PortalLiveTurn.turnYaw(180f));
        assertEquals(0f, PortalLiveTurn.turnYaw(-180f));
        assertEquals(-90f, PortalLiveTurn.turnYaw(90f));
        assertEquals(90f, PortalLiveTurn.turnYaw(-90f));
        assertEquals(-135f, PortalLiveTurn.turnYaw(45f));
        // A yaw that has wound round several times, as an entity's can.
        assertEquals(-170f, PortalLiveTurn.turnYaw(730f));
        assertEquals(170f, PortalLiveTurn.turnYaw(-730f));
    }

    @Test
    @DisplayName("Velocity and knockback flip along the floor and keep their lift")
    void velocityTurns() {
        assertEquals(new PortalLiveTurn.Point(-0.4, 0.36, 0.2), PortalLiveTurn.turnVelocity(0.4, 0.36, -0.2));
    }

    @Test
    @DisplayName("Turning twice gives the input back, for every kind of value")
    void twiceIsNothing() {
        double[][] points = {{0, 0, 0}, {2.25, 1, 10.5}, {-3.5, 4, 6.5}, {19, 2, -1}, {7.5, 1, 6.5}};
        for (double[] p : points) {
            PortalLiveTurn.Point once = TURN.turn(p[0], p[1], p[2]);
            assertEquals(new PortalLiveTurn.Point(p[0], p[1], p[2]), TURN.turn(once));
            PortalLiveTurn.Point pushed = PortalLiveTurn.turnVelocity(p[0], p[1], p[2]);
            PortalLiveTurn.Point back = PortalLiveTurn.turnVelocity(pushed.x(), pushed.y(), pushed.z());
            assertEquals(p[0], back.x());
            assertEquals(p[1], back.y());
            assertEquals(p[2], back.z());
        }
        for (int x = -4; x < 20; x++) {
            for (int z = -2; z < 15; z++) {
                PortalLiveTurn.Cell cell = new PortalLiveTurn.Cell(x, 3, z);
                assertEquals(cell, TURN.turnCell(TURN.turnCell(cell)));
            }
        }
        for (float yaw = -180f; yaw < 180f; yaw += 7.5f) {
            assertEquals(yaw, PortalLiveTurn.turnYaw(PortalLiveTurn.turnYaw(yaw)), 1e-4f);
        }
    }

    @Test
    @DisplayName("A frame with no size is refused")
    void needsSize() {
        assertThrows(IllegalArgumentException.class, () -> new PortalLiveTurn(0, 13));
        assertThrows(IllegalArgumentException.class, () -> new PortalLiveTurn(15, -1));
    }
}

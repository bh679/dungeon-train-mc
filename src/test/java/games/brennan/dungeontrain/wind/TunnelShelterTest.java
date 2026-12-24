package games.brennan.dungeontrain.wind;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The frostbite's tunnel shelter: dug into solid fill you are warm; a doorway, a mouth or an open side is cold. */
final class TunnelShelterTest {

    private static final int FEET = 64;

    /** Whole-block cells, so each layout below reads as block coordinates. */
    @FunctionalInterface
    private interface Cells {
        boolean solid(int x, int y, int z);
    }

    private static boolean sheltered(Cells cells, int x, int z) {
        GroundExposure.Solidity probe =
                (px, py, pz) -> cells.solid((int) Math.floor(px), (int) Math.floor(py), (int) Math.floor(pz));
        return TunnelShelter.inTunnel(probe, x + 0.5, FEET + 0.05, z + 0.5);
    }

    private static boolean standingRows(int y) {
        return y == FEET || y == FEET + 1;
    }

    /** Fill over x 0..24, z 0..4 with a two-high tunnel along X through {@code minZ..maxZ}, open at both ends. */
    private static Cells fillWithTunnel(int minZ, int maxZ) {
        return (x, y, z) -> x >= 0 && x <= 24 && z >= 0 && z <= 4 && !(standingRows(y) && z >= minZ && z <= maxZ);
    }

    @Test
    @DisplayName("a straight tunnel open at both ends is warm along its length")
    void straightTunnel() {
        for (int x = 1; x <= 23; x++) assertTrue(sheltered(fillWithTunnel(2, 2), x, 2), "x=" + x);
    }

    @Test
    @DisplayName("a two-wide tunnel is warm in either lane")
    void twoWide() {
        assertTrue(sheltered(fillWithTunnel(2, 3), 12, 2));
        assertTrue(sheltered(fillWithTunnel(2, 3), 12, 3));
    }

    @Test
    @DisplayName("a tunnel across the train is warm")
    void acrossTheTrain() {
        Cells cells = (x, y, z) -> z >= 0 && z <= 4 && !(standingRows(y) && x == 12);
        assertTrue(sheltered(cells, 12, 2));
    }

    @Test
    @DisplayName("the end of a dead-end tunnel is warm")
    void deadEnd() {
        Cells cells = (x, y, z) -> z >= 0 && z <= 4 && !(standingRows(y) && z == 2 && x <= 12);
        assertTrue(sheltered(cells, 12, 2));
    }

    @Test
    @DisplayName("the tunnel's mouth is cold")
    void mouth() {
        assertFalse(sheltered(fillWithTunnel(2, 2), 0, 2));
        assertFalse(sheltered(fillWithTunnel(2, 2), 24, 2));
    }

    @Test
    @DisplayName("a one-block-thick doorway is cold")
    void doorway() {
        Cells cells = (x, y, z) -> x == 0 && !(standingRows(y) && z == 2);
        assertFalse(sheltered(cells, 0, 2));
    }

    @Test
    @DisplayName("an open carriage-width room is cold")
    void openRoom() {
        for (int z = 0; z <= 4; z++) assertFalse(sheltered((x, y, cz) -> cz == -1 || cz == 5, 12, z), "z=" + z);
    }

    @Test
    @DisplayName("fill on one side only is cold")
    void oneSideOpen() {
        assertFalse(sheltered((x, y, z) -> z >= 3, 12, 2));
    }

    @Test
    @DisplayName("a trench with sides at foot height only is cold")
    void shallowTrench() {
        assertFalse(sheltered((x, y, z) -> y == FEET && z != 2, 12, 2));
    }

    @Test
    @DisplayName("nothing around is cold")
    void open() {
        assertFalse(sheltered((x, y, z) -> false, 0, 0));
    }
}

package games.brennan.dungeontrain.wind;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The feet stand at block (0, 64, 0) on ground filling everything below y 64. */
final class WorldShelterTest {

    private static final int FEET = 64;
    private static final double EYE = 1.62;

    @FunctionalInterface
    private interface Blocks {
        boolean at(int x, int y, int z);
    }

    private static boolean enclosed(Blocks blocks) {
        GroundExposure.Solidity probe = (x, y, z) -> {
            int by = (int) Math.floor(y);
            return by < FEET || blocks.at((int) Math.floor(x), by, (int) Math.floor(z));
        };
        return WorldShelter.enclosed(probe, 0.5, FEET + 0.05, 0.5, EYE);
    }

    /** A hollow box whose walls stand {@code r} blocks out and whose roof is {@code h} blocks above the feet. */
    private static boolean room(int x, int y, int z, int r, int h) {
        int out = Math.max(Math.abs(x), Math.abs(z));
        return (out == r && y <= FEET + h) || (y == FEET + h && out <= r);
    }

    @Test
    void openGroundIsCold() {
        assertFalse(enclosed((x, y, z) -> false));
    }

    @Test
    void roofAloneIsCold() {
        assertFalse(enclosed((x, y, z) -> y == FEET + 4));
    }

    @Test
    void underATreeIsCold() {
        assertFalse(enclosed((x, y, z) -> (x == 1 && z == 0) || y == FEET + 4));
    }

    @Test
    void overhangAgainstACliffIsCold() {
        assertFalse(enclosed((x, y, z) -> x >= 1 || (y == FEET + 3 && x >= -3)));
    }

    @Test
    void closedRoomIsWarm() {
        assertTrue(enclosed((x, y, z) -> room(x, y, z, 4, 4)));
        assertTrue(enclosed((x, y, z) -> room(x, y, z, 8, 15)));
    }

    @Test
    void roomWithADoorwayIsWarm() {
        assertTrue(enclosed((x, y, z) -> room(x, y, z, 4, 4) && !(x == 4 && z == 0 && y < FEET + 2)));
    }

    @Test
    void walledYardWithoutARoofIsCold() {
        assertFalse(enclosed((x, y, z) -> room(x, y, z, 4, 4) && y != FEET + 4));
    }

    @Test
    void straightTunnelIsWarmButItsMouthIsNot() {
        assertTrue(enclosed((x, y, z) -> z != 0 || y >= FEET + 2));
        assertFalse(enclosed((x, y, z) -> x >= 0 && (z != 0 || y >= FEET + 2)));
    }

    @Test
    void holeNeedsALid() {
        assertFalse(enclosed((x, y, z) -> (x != 0 || z != 0) && y < FEET + 3));
        assertTrue(enclosed((x, y, z) -> ((x != 0 || z != 0) && y < FEET + 3) || y == FEET + 3));
    }

    @Test
    void tooLargeOrTooTallReadsAsOpen() {
        assertFalse(enclosed((x, y, z) -> room(x, y, z, 14, 4)));
        assertFalse(enclosed((x, y, z) -> room(x, y, z, 4, 40)));
    }

    @Test
    void bottomOfATallTowerIsWarm() {
        assertTrue(enclosed((x, y, z) -> room(x, y, z, 4, 28)));
    }
}

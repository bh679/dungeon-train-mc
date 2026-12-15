package games.brennan.dungeontrain.ship.sable;

import games.brennan.dungeontrain.ship.sable.TracksideColliderFilter.Box;
import games.brennan.dungeontrain.train.CarriageDims;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The box of cells hidden from Sable's physics, and the emptying of an uploaded section. */
final class TracksideColliderFilterTest {

    private static final int TRAIN_Y = 78;
    private static final int SOLID = 7;

    /** Default train: 7 wide, 7 high. */
    private static final Box BOX = Box.of(CarriageDims.DEFAULT, TRAIN_Y);

    private static int[] solidSection() {
        int[] cells = new int[16 * 16 * 16];
        Arrays.fill(cells, SOLID);
        return cells;
    }

    private static int cell(int[] cells, int x, int y, int z) {
        return cells[(x & 15) + ((z & 15) << 4) + ((y & 15) << 8)];
    }

    @Test
    @DisplayName("covers one block beside the train on each side and one above, not the rails")
    void boxEdges() {
        assertEquals(new Box(78, 85, -1, 7), BOX);
        assertTrue(BOX.contains(78, -1));
        assertTrue(BOX.contains(85, 7));
        assertFalse(BOX.contains(78, -2));
        assertFalse(BOX.contains(78, 8));
        assertFalse(BOX.contains(77, 3), "rail row stays in the scene");
        assertFalse(BOX.contains(86, 3));
    }

    @Test
    @DisplayName("follows the world's own train size and height")
    void otherDims() {
        CarriageDims d = CarriageDims.DEFAULT;
        CarriageDims wide = new CarriageDims(d.length(), d.width() + 4, d.height() + 2);
        assertEquals(new Box(100, 100 + d.height() + 2, -1, d.width() + 4), Box.of(wide, 100));
    }

    @Test
    @DisplayName("empties exactly the box in the sections either side of z = 0")
    void emptiesOnlyTheBox() {
        for (int sectionZ : new int[] {-1, 0}) {
            for (int sectionY : new int[] {4, 5}) {
                int[] out = TracksideColliderFilter.filterSection(BOX, sectionY, sectionZ, solidSection());
                for (int y = sectionY * 16; y < sectionY * 16 + 16; y++) {
                    for (int z = sectionZ * 16; z < sectionZ * 16 + 16; z++) {
                        int expected = BOX.contains(y, z) ? TracksideColliderFilter.EMPTY_CELL : SOLID;
                        assertEquals(expected, cell(out, 0, y, z), "y=" + y + " z=" + z);
                        assertEquals(expected, cell(out, 15, y, z), "y=" + y + " z=" + z);
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("leaves the caller's array alone, and returns it as is when the box is elsewhere")
    void doesNotMutate() {
        int[] in = solidSection();
        TracksideColliderFilter.filterSection(BOX, 4, 0, in);
        assertTrue(Arrays.stream(in).allMatch(v -> v == SOLID));
        assertSame(in, TracksideColliderFilter.filterSection(BOX, 3, 0, in));
        assertSame(in, TracksideColliderFilter.filterSection(BOX, 4, 1, in));
        assertSame(in, TracksideColliderFilter.filterSection(BOX, 4, -2, in));
    }

    @Test
    @DisplayName("never reaches a carriage plot")
    void plotsAreOutside() {
        assertFalse(BOX.contains(80, 20_481_029));
        assertFalse(BOX.touchesSection(5, 20_481_029 >> 4));
    }
}

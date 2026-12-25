package games.brennan.dungeontrain.portal;

import games.brennan.dungeontrain.train.CarriageDims;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How a room is laid over the middle carriage, one axis at a time. */
final class PortalMiddleBlastTest {

    private static final int[] ROOM_SIZES = {3, 5, 7, 9, 11, 13, 29, 64, 90};

    @Test
    @DisplayName("the middle's outer layers answer to the room's outer layers, whatever the room's size")
    void shellMeetsShell() {
        for (int room : ROOM_SIZES) {
            for (int middle : new int[] {2, 7, 9}) {
                assertEquals(0, PortalMiddleBlast.roomCellFor(0, middle, room));
                assertEquals(room - 1, PortalMiddleBlast.roomCellFor(middle - 1, middle, room));
            }
            assertEquals(0, PortalMiddleBlast.roomCellFor(0, 1, room), "a one-block wall is its front end");
        }
    }

    @Test
    @DisplayName("the middle's inside answers to the room's inside, never to a wall, front to back")
    void insideStaysInside() {
        for (int room : ROOM_SIZES) {
            for (int middle : new int[] {7, 9}) {
                int previous = 0;
                for (int cell = 1; cell < middle - 1; cell++) {
                    int got = PortalMiddleBlast.roomCellFor(cell, middle, room);
                    assertTrue(got >= 1 && got <= room - 2, "room " + room + " cell " + cell + " got " + got);
                    assertTrue(got >= previous, "room " + room + " runs backwards at " + cell);
                    previous = got;
                }
            }
        }
    }

    @Test
    @DisplayName("a room the middle's own size matches it block for block")
    void sameSizeIsIdentity() {
        for (int cell = 0; cell < 9; cell++) {
            assertEquals(cell, PortalMiddleBlast.roomCellFor(cell, 9, 9));
        }
    }

    @Test
    @DisplayName("a bigger room is sampled evenly, the same from either end")
    void evenFromBothEnds() {
        for (int cell = 0; cell < 7; cell++) {
            assertEquals(12, PortalMiddleBlast.roomCellFor(cell, 7, 13)
                + PortalMiddleBlast.roomCellFor(6 - cell, 7, 13));
        }
    }

    @Test
    @DisplayName("both ends of the pair point at the same middle block")
    void bothEndsAgree() {
        CarriageDims dims = new CarriageDims(9, 7, 7);
        for (PortalCorridorKind kind : PortalCorridorKind.values()) {
            int entry = PortalCorridorSize.originOffsetX(PortalCarriageRole.ENTRY, dims, kind);
            int exit = 2 * dims.length()
                + PortalCorridorSize.originOffsetX(PortalCarriageRole.EXIT, dims, kind);
            assertEquals(
                entry + PortalCentreWall.shiftFromCorridor(dims, kind, PortalCarriageRole.ENTRY),
                exit + PortalCentreWall.shiftFromCorridor(dims, kind, PortalCarriageRole.EXIT));
        }
    }
}

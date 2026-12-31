package games.brennan.dungeontrain.portal;

import games.brennan.dungeontrain.train.CarriageDims;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A turned room's doors against the hallways of the world it is stood in. Worked from where the
 * stamp itself puts the room and the two hallways ({@link PortalRoomLayout}), not from the door
 * arithmetic under test.
 */
class PortalTurnedDoorsTest {

    private static final int LENGTH = 13;

    private static PortalRoomSettings doors(int entry, int exit, int entryHeight, int exitHeight) {
        return PortalRoomSettings.DEFAULT
            .withDoorOffset(new PortalRoomDoorOffset(entry))
            .withExitDoorOffset(new PortalRoomDoorOffset(exit))
            .withDoorHeightOffset(new PortalRoomDoorHeightOffset(entryHeight))
            .withExitDoorHeightOffset(new PortalRoomDoorHeightOffset(exitHeight));
    }

    /** Where a room's two hallway mouths stand against its own box: first cell across, and floor row. */
    private record Mouths(int entryZ, int entryY, int exitZ, int exitY) {

        static Mouths of(CarriageDims dims, Vec3i size, PortalRoomSettings settings) {
            PortalCarriageLayout layout = new PortalCarriageLayout(9, dims.height(), dims.width());
            BlockPos entry = BlockPos.ZERO;
            BlockPos room = PortalRoomLayout.roomOrigin(entry, dims, layout, size.getZ(), size.getY(),
                settings.doorOffset().value(), settings.doorHeightOffset().value());
            int exitZ = PortalRoomLayout.exitDoorDeltaZ(dims, size.getZ(),
                settings.doorOffset().value(), settings.exitDoorOffset().value());
            int exitY = PortalRoomLayout.exitDoorDeltaY(dims, size.getY(),
                settings.doorHeightOffset().value(), settings.exitDoorHeightOffset().value());
            return new Mouths(-room.getZ(), -room.getY(), exitZ - room.getZ(), exitY - room.getY());
        }

        /** The same mouths once the room is turned: the ends swap, and each mouth is mirrored across. */
        Mouths turned(int roomWidth, int hallwayWidth) {
            return new Mouths(mirror(exitZ, roomWidth, hallwayWidth), exitY,
                mirror(entryZ, roomWidth, hallwayWidth), entryY);
        }

        private static int mirror(int firstCell, int roomWidth, int hallwayWidth) {
            return roomWidth - 1 - (firstCell + hallwayWidth - 1);
        }
    }

    @Test
    @DisplayName("Each hallway of this world meets the turned room's door, for every door a room can have")
    void doorsMeet() {
        int met = 0;
        int refused = 0;
        for (int carriageWidth = 5; carriageWidth <= 10; carriageWidth++) {
            for (int carriageHeight = 5; carriageHeight <= 7; carriageHeight++) {
                CarriageDims dims = new CarriageDims(9, carriageWidth, carriageHeight);
                int minWidth = PortalRoomLayout.minWidth(dims);
                int minHeight = PortalRoomLayout.minHeight(dims);
                for (int width = minWidth; width <= minWidth + 7; width++) {
                    for (int height = minHeight; height <= minHeight + 3; height += 3) {
                        Vec3i size = new Vec3i(LENGTH, height, width);
                        int max = PortalRoomLayout.maxDoorOffset(dims, width);
                        int maxHeight = PortalRoomLayout.maxDoorHeightOffset(dims, height);
                        for (int entry = -max; entry <= max; entry++) {
                            for (int exit = -max; exit <= max; exit++) {
                                for (int entryHeight = 0; entryHeight <= maxHeight; entryHeight++) {
                                    PortalRoomSettings host = doors(entry, exit, entryHeight, maxHeight - entryHeight);
                                    if (check(dims, size, host)) met++;
                                    else refused++;
                                }
                            }
                        }
                    }
                }
            }
        }
        assertTrue(met > 1000, "only " + met + " rooms met");
        assertTrue(refused > 0, "no room was ever refused: the unmeetable case is not being reached");
    }

    /** True when the copy was made and its doors meet; false when it was refused, rightly. */
    private static boolean check(CarriageDims dims, Vec3i size, PortalRoomSettings host) {
        String what = dims + " room " + size + " " + host.toTag();
        Mouths wanted = Mouths.of(dims, size, host).turned(size.getZ(), dims.width());
        PortalRoomSettings turned = PortalTurnedCopy.turnedSettings(host, dims, size);
        if (turned == null) {
            assertTrue(!reachable(dims, size, wanted.entryZ()) || !reachable(dims, size, wanted.exitZ()),
                () -> "refused, yet both doors could have been met: " + what);
            return false;
        }
        assertEquals(wanted, Mouths.of(dims, size, turned), () -> what);
        return true;
    }

    /** Whether any door offset this room allows puts a hallway mouth at {@code mouthZ}. */
    private static boolean reachable(CarriageDims dims, Vec3i size, int mouthZ) {
        int max = PortalRoomLayout.maxDoorOffset(dims, size.getZ());
        for (int offset = -max; offset <= max; offset++) {
            if (Mouths.of(dims, size, doors(offset, offset, 0, 0)).entryZ() == mouthZ) return true;
        }
        return false;
    }

    @Test
    @DisplayName("A room with no spare width keeps its door in the middle, whatever the carriage width")
    void tightRoom() {
        for (int carriageWidth = 5; carriageWidth <= 10; carriageWidth++) {
            CarriageDims dims = new CarriageDims(9, carriageWidth, 7);
            int width = PortalRoomLayout.minWidth(dims);
            assertEquals(OptionalInt.of(0), PortalTurnedCopy.turnedDoorOffset(dims, width, 0),
                "carriage width " + carriageWidth);
        }
    }

    @Test
    @DisplayName("An odd-width room on an odd-width carriage mirrors its door offset; heights are kept and swap ends")
    void plainMirror() {
        CarriageDims dims = new CarriageDims(9, 7, 7);
        Vec3i size = new Vec3i(LENGTH, PortalRoomLayout.minHeight(dims) + 4, 15);
        PortalRoomSettings turned = PortalTurnedCopy.turnedSettings(doors(2, -3, 1, 4), dims, size);
        assertNotNull(turned);
        assertEquals(3, turned.doorOffset().value());
        assertEquals(-2, turned.exitDoorOffset().value());
        assertEquals(4, turned.doorHeightOffset().value());
        assertEquals(1, turned.exitDoorHeightOffset().value());
    }

    @Test
    @DisplayName("An even-width room on an odd-width carriage is refused only at the one door it cannot mirror")
    void evenRoomEdge() {
        CarriageDims dims = new CarriageDims(9, 7, 7);
        int width = 14; // five spare cells: offsets -2..2
        Vec3i size = new Vec3i(LENGTH, PortalRoomLayout.minHeight(dims), width);
        assertEquals(2, PortalRoomLayout.maxDoorOffset(dims, width));
        assertEquals(OptionalInt.of(-1), PortalTurnedCopy.turnedDoorOffset(dims, width, 0));
        assertEquals(OptionalInt.of(1), PortalTurnedCopy.turnedDoorOffset(dims, width, -2));
        assertEquals(OptionalInt.empty(), PortalTurnedCopy.turnedDoorOffset(dims, width, 2));
        assertNull(PortalTurnedCopy.turnedSettings(doors(0, 2, 0, 0), dims, size));
    }
}

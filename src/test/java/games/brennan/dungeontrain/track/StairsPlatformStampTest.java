package games.brennan.dungeontrain.track;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The stairs platform's anchor contract: the template's bedrock marker lands on the stairs' centre
 * top, and local +Z runs away from the line on either side.
 */
final class StairsPlatformStampTest {

    private static final int CENTRE_X = 100;
    private static final int DECK_Y = 64;
    private static final Vec3i DEFAULT_SIZE = new Vec3i(7, 4, 3);

    @Test
    @DisplayName("Without a marker: centred on X, deck row, one in from the line")
    void defaultAnchor() {
        assertEquals(new BlockPos(3, 0, 1), StairsPlatformStamp.defaultAnchor(DEFAULT_SIZE));
        assertEquals(new BlockPos(3, 0, 1), StairsPlatformStamp.defaultAnchor(new Vec3i(8, 4, 3)));
        assertEquals(new BlockPos(0, 0, 0), StairsPlatformStamp.defaultAnchor(new Vec3i(1, 1, 1)));
    }

    @Test
    @DisplayName("+Z side, default anchor: corridor face one in from the stairs' centre, growing to +Z")
    void plusZSide() {
        BoundingBox box = StairsPlatformStamp.box(CENTRE_X, 21, DECK_Y, DEFAULT_SIZE,
            StairsPlatformStamp.defaultAnchor(DEFAULT_SIZE), false);
        assertEquals(new BoundingBox(97, 64, 20, 103, 67, 22), box);
    }

    @Test
    @DisplayName("-Z side, default anchor: growing to -Z")
    void minusZSide() {
        BoundingBox box = StairsPlatformStamp.box(CENTRE_X, 9, DECK_Y, DEFAULT_SIZE,
            StairsPlatformStamp.defaultAnchor(DEFAULT_SIZE), true);
        assertEquals(new BoundingBox(97, 64, 8, 103, 67, 10), box);
    }

    @Test
    @DisplayName("A moved marker moves the platform against the stairs, mirrored on the -Z side")
    void markerMovesPlatform() {
        // Marker at the left end, one row up, at the far edge: the platform hangs +X of the stairs,
        // one block lower, and towards the line.
        BlockPos anchor = new BlockPos(0, 1, 2);
        BoundingBox plus = StairsPlatformStamp.box(CENTRE_X, 21, DECK_Y, DEFAULT_SIZE, anchor, false);
        assertEquals(new BoundingBox(100, 63, 19, 106, 66, 21), plus);
        BoundingBox minus = StairsPlatformStamp.box(CENTRE_X, 9, DECK_Y, DEFAULT_SIZE, anchor, true);
        assertEquals(new BoundingBox(100, 63, 9, 106, 66, 11), minus);
    }

    @Test
    @DisplayName("The marker cell itself always lands on the stairs' centre top")
    void anchorLandsOnCentreTop() {
        BlockPos anchor = new BlockPos(5, 2, 0);
        Vec3i size = new Vec3i(9, 5, 4);
        for (boolean flipped : new boolean[] {false, true}) {
            BoundingBox box = StairsPlatformStamp.box(CENTRE_X, 21, DECK_Y, size, anchor, flipped);
            assertEquals(CENTRE_X, box.minX() + anchor.getX());
            assertEquals(DECK_Y, box.minY() + anchor.getY());
            assertEquals(21, StairsPlatformStamp.worldZ(21, anchor, anchor.getZ(), flipped));
            assertTrue(box.isInside(CENTRE_X, DECK_Y, 21));
        }
    }

    @Test
    @DisplayName("Template-local z counts away from the line on either side")
    void localZMapsAway() {
        BlockPos anchor = StairsPlatformStamp.defaultAnchor(DEFAULT_SIZE);
        assertEquals(22, StairsPlatformStamp.worldZ(21, anchor, 2, false));
        assertEquals(8, StairsPlatformStamp.worldZ(9, anchor, 2, true));
    }
}

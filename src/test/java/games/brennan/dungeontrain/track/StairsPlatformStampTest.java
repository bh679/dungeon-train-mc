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

    @Test
    @DisplayName("A marker that pulls the platform into the corridor is clipped out of it")
    void corridorIsNeverWritten() {
        // Corridor z 10..18; +Z platform whose box reaches back to z 17.
        BoundingBox box = new BoundingBox(97, 64, 17, 103, 67, 22);
        BoundingBox w = StairsPlatformStamp.writable(box, 10, 18, false, null);
        assertEquals(new BoundingBox(97, 64, 19, 103, 67, 22), w);
        // -Z platform reaching into the corridor from below.
        BoundingBox minus = new BoundingBox(97, 64, 5, 103, 67, 11);
        assertEquals(new BoundingBox(97, 64, 5, 103, 67, 9), StairsPlatformStamp.writable(minus, 10, 18, true, null));
        // Entirely inside the corridor: nothing to write.
        assertEquals(null, StairsPlatformStamp.writable(new BoundingBox(97, 64, 11, 103, 67, 15), 10, 18, false, null));
    }

    @Test
    @DisplayName("A repair writes only inside its region")
    void regionClips() {
        BoundingBox box = new BoundingBox(97, 64, 20, 103, 67, 22);
        BoundingBox region = new BoundingBox(100, -64, 16, 115, 319, 31);
        assertEquals(new BoundingBox(100, 64, 20, 103, 67, 22),
            StairsPlatformStamp.writable(box, 10, 18, false, region));
        assertEquals(new BoundingBox(100, 64, 20, 103, 67, 22), TrackGenerator.intersect(box, region));
        assertEquals(box, TrackGenerator.intersect(box, null));
        assertEquals(null, TrackGenerator.intersect(box, new BoundingBox(200, 0, 0, 210, 10, 10)));
    }

    @Test
    @DisplayName("Only chunks more than one away from the stairs' chunk are deferred")
    void chunksBeyondWindow() {
        // Stairs chunk (6, 0); a 32-long platform reaching from x 70 to 101, z 8..39.
        BoundingBox box = new BoundingBox(70, 64, 8, 101, 67, 39);
        java.util.List<Long> beyond = StairsPlatformStamp.chunksBeyond(box, new net.minecraft.world.level.ChunkPos(6, 0));
        // X chunks 4..6 are in the window (4 is -2: deferred); z chunks 0..2 (2 is +2: deferred).
        assertTrue(beyond.contains(net.minecraft.world.level.ChunkPos.asLong(4, 0)));
        assertTrue(beyond.contains(net.minecraft.world.level.ChunkPos.asLong(5, 2)));
        assertTrue(!beyond.contains(net.minecraft.world.level.ChunkPos.asLong(5, 1)));
        assertTrue(!beyond.contains(net.minecraft.world.level.ChunkPos.asLong(6, 0)));
        assertEquals(5, beyond.size());   // (4,0) (4,1) (4,2) (5,2) (6,2)
    }
}

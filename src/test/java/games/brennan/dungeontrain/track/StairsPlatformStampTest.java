package games.brennan.dungeontrain.track;

import net.minecraft.core.Vec3i;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The stairs platform's anchor contract: centred on X, near face on the corridor, floor on the deck. */
final class StairsPlatformStampTest {

    private static final int CENTRE_X = 100;
    private static final int FLOOR_Y = 64;

    @Test
    @DisplayName("+Z side: near face at the corridor, growing outward to +Z, centred on the column")
    void plusZSide() {
        BoundingBox box = StairsPlatformStamp.box(CENTRE_X, 20, FLOOR_Y, new Vec3i(7, 4, 3), false);
        assertEquals(new BoundingBox(97, 64, 20, 103, 67, 22), box);
    }

    @Test
    @DisplayName("-Z side: near face at the corridor, growing outward to -Z")
    void minusZSide() {
        BoundingBox box = StairsPlatformStamp.box(CENTRE_X, 10, FLOOR_Y, new Vec3i(7, 4, 3), true);
        assertEquals(new BoundingBox(97, 64, 8, 103, 67, 10), box);
    }

    @Test
    @DisplayName("An even length puts its extra block on +X")
    void evenLengthLeansPlusX() {
        BoundingBox box = StairsPlatformStamp.box(CENTRE_X, 20, FLOOR_Y, new Vec3i(8, 4, 3), false);
        assertEquals(97, box.minX());
        assertEquals(104, box.maxX());
    }

    @Test
    @DisplayName("Template-local z counts away from the corridor on either side")
    void localZMapsAway() {
        assertEquals(22, StairsPlatformStamp.worldZ(20, 2, false));
        assertEquals(8, StairsPlatformStamp.worldZ(10, 2, true));
    }

    @Test
    @DisplayName("The 3-wide stair column always sits inside a default platform")
    void stairColumnInside() {
        BoundingBox box = StairsPlatformStamp.box(CENTRE_X, 20, FLOOR_Y, new Vec3i(7, 4, 3), false);
        for (int x = CENTRE_X - 1; x <= CENTRE_X + 1; x++) {
            for (int z = 20; z <= 22; z++) {
                assertEquals(true, box.isInside(x, FLOOR_Y, z));
            }
        }
    }
}

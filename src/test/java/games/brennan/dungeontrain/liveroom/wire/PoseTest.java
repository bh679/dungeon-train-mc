package games.brennan.dungeontrain.liveroom.wire;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PoseTest {

    @Test
    @DisplayName("a pose is 13 bytes and comes back as it was written")
    void roundTrip() {
        Pose pose = new Pose(255, -32768, 32767, 1, -1, -127, 127, 0xff, 0xf8);
        ByteBuffer out = ByteBuffer.allocate(Pose.BYTES);
        pose.write(out);
        assertEquals(0, out.remaining());
        assertEquals(pose, Pose.read(out.flip()));
    }

    @Test
    @DisplayName("blocks and degrees survive to within one step")
    void fromBlocksAndDegrees() {
        Pose pose = Pose.of(2, 12.5, -3.25, 100.0078125, 90f, -45f, 30f, Pose.SPRINT | Pose.ON_GROUND, 8, 5);
        assertEquals(2, pose.slot());
        assertEquals(12.5, pose.blockX());
        assertEquals(-3.25, pose.blockY());
        assertEquals(100.0078125, pose.blockZ());
        assertEquals(90f, pose.yawDegrees(), 0.01f);
        assertEquals(-45f, pose.pitchDegrees(), 0.75f);
        assertEquals(30f, pose.headYawOffsetDegrees(), 1.5f);
        assertTrue(pose.has(Pose.SPRINT));
        assertTrue(pose.has(Pose.ON_GROUND));
        assertFalse(pose.has(Pose.SNEAK));
        assertEquals(8, pose.hotbarSlot());
        assertEquals(5, pose.poseNumber());
    }

    @Test
    @DisplayName("a position outside the room's 256 blocks is held at the edge, not wrapped")
    void clampsPosition() {
        Pose pose = Pose.of(0, 1_000, -1_000, 0, 0f, 200f, -400f, 0, 0, 0);
        assertEquals(32767, pose.x());
        assertEquals(-32768, pose.y());
        assertEquals(127, pose.pitch());
        assertEquals(-127, pose.headYaw());
    }

    @Test
    @DisplayName("yaw wraps round the circle: 270 degrees is the same as -90")
    void yawWraps() {
        assertEquals(Pose.of(0, 0, 0, 0, -90f, 0f, 0f, 0, 0, 0).yaw(), Pose.of(0, 0, 0, 0, 270f, 0f, 0f, 0, 0, 0).yaw());
    }
}

package games.brennan.dungeontrain.portal.tribute;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TributeRoomCameraTest {

    /** A 3 wide x 2 tall screen with its bottom-left at {@code origin}, laid along {@code across}. */
    private static List<BlockPos> screen(BlockPos origin, Direction across) {
        return List.of(origin, origin.relative(across), origin.relative(across, 2),
            origin.above(), origin.above().relative(across), origin.above().relative(across, 2));
    }

    @Test
    void southFacingScreenStandsTheViewerSouthLookingNorth() {
        // Screen on the north wall at z=1, x 4..6, y 2..3; floor surface at y=1.
        TributeRoomCamera.Pose pose = TributeRoomCamera.facing(screen(new BlockPos(4, 2, 1), Direction.EAST), Direction.SOUTH, 1);
        assertEquals(5.5, pose.x(), 1e-9);
        assertEquals(1, pose.y(), 1e-9);
        assertEquals(1.5 + 0.5 + TributeRoomCamera.STAND_OFF, pose.z(), 1e-9);
        // Eyes 0.38 below the picture's centre, STAND_OFF from its face.
        assertEquals(-Math.toDegrees(Math.atan2(3.0 - 2.62, TributeRoomCamera.STAND_OFF)), pose.pitch(), 1e-4);
        assertEquals(0f, net.minecraft.util.Mth.wrapDegrees(180f - pose.yaw()), 1e-4, "looking north");
        // Eye at y=2.62 and the screen's centre at y=3: looking slightly up.
        assertTrue(pose.pitch() < 0, "pitch up is negative");
        assertTrue(pose.pitch() > -20);
    }

    @Test
    void everyFacingLooksBackAtTheScreen() {
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            Direction across = facing.getClockWise();
            TributeRoomCamera.Pose pose = TributeRoomCamera.facing(screen(new BlockPos(10, 5, 10), across), facing, 4);
            assertEquals(0f, net.minecraft.util.Mth.wrapDegrees(facing.getOpposite().toYRot() - pose.yaw()), 1e-4, facing.toString());
            // The stand point is out from the screen along its facing.
            double centreX = 10 + 0.5 + across.getStepX();
            double centreZ = 10 + 0.5 + across.getStepZ();
            assertEquals(centreX + facing.getStepX() * (0.5 + TributeRoomCamera.STAND_OFF), pose.x(), 1e-9);
            assertEquals(centreZ + facing.getStepZ() * (0.5 + TributeRoomCamera.STAND_OFF), pose.z(), 1e-9);
        }
    }

    @Test
    void theLookLandsOnThePictureCentreForEveryFacingAndFootHeight() {
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            List<BlockPos> screen = screen(new BlockPos(10, 5, 10), facing.getClockWise());
            TributeRoomCamera.Centre c = TributeRoomCamera.centre(screen, facing);
            for (double feet : new double[] {3.0, 3.0625, 3.5, 4.0, 5.0}) {
                TributeRoomCamera.Pose pose = TributeRoomCamera.facing(screen, facing, feet);
                assertEquals(feet, pose.y(), 1e-9);
                // Walk the look ray STAND_OFF along its horizontal reach: it must land on the centre.
                double yaw = Math.toRadians(pose.yaw()), pitch = Math.toRadians(pose.pitch());
                double horizontal = TributeRoomCamera.STAND_OFF;
                double hitX = pose.x() - Math.sin(yaw) * horizontal;
                double hitZ = pose.z() + Math.cos(yaw) * horizontal;
                double hitY = feet + TributeRoomCamera.EYE_HEIGHT - Math.tan(pitch) * horizontal;
                assertEquals(c.x(), hitX, 1e-6, facing + " x at feet " + feet);
                assertEquals(c.y(), hitY, 1e-6, facing + " y at feet " + feet);
                assertEquals(c.z(), hitZ, 1e-6, facing + " z at feet " + feet);
            }
        }
    }

    @Test
    void standingHigherLooksLessUp() {
        List<BlockPos> screen = screen(new BlockPos(4, 2, 1), Direction.EAST);
        float low = TributeRoomCamera.facing(screen, Direction.SOUTH, 1).pitch();
        float high = TributeRoomCamera.facing(screen, Direction.SOUTH, 1.0625).pitch();
        assertTrue(high > low, "a carpet's height raises the eyes, so the look tips down");
    }

    @Test
    void refusesAnEmptyScreen() {
        assertThrows(IllegalArgumentException.class, () -> TributeRoomCamera.facing(List.of(), Direction.NORTH, 0));
    }
}
